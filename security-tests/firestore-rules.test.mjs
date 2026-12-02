import test, {before} from 'node:test';
import assert from 'node:assert/strict';

const project='demo-track-audit';
const base=`http://127.0.0.1:8091/v1/projects/${project}/databases/(default)/documents/`;
function token(uid,email,verified=true,provider='google.com'){
  const now=Math.floor(Date.now()/1000);
  const enc=x=>Buffer.from(JSON.stringify(x)).toString('base64url');
  return enc({alg:'none',typ:'JWT'})+'.'+enc({aud:project,iss:`https://securetoken.google.com/${project}`,sub:uid,user_id:uid,iat:now,exp:now+3600,auth_time:now,email,email_verified:verified,firebase:{identities:{},sign_in_provider:provider}})+'.';
}
const admin=token('admin','Admin@example.invalid');
const user=token('alice','alice@example.invalid');
const unverified=token('pretender','Admin@example.invalid',false,'password');
const anonymous=token('guest','Admin@example.invalid',true,'anonymous');
async function request(path,auth,body){
  const response=await fetch(base+path,{method:body?'PATCH':'GET',headers:{...(auth?{Authorization:`Bearer ${auth}`}:{ }),'Content-Type':'application/json'},...(body?{body:JSON.stringify(body)}:{})});
  const result=await response.json();
  return {status:response.status,result};
}
const content={fields:{test:{booleanValue:true}}};
before(async()=>{
  assert.equal((await request('app_config/admins','owner',{fields:{emails:{arrayValue:{values:[{stringValue:'Admin@example.invalid'}]}}}})).status,200);
  assert.equal((await request('users/alice','owner',content)).status,200);
  assert.equal((await request('users/alice/backups/kept','owner',content)).status,200);
  assert.equal((await request('app_config/update','owner',content)).status,200);
});
for(const [name,auth,allowed] of [['verified admin',admin,true],['unverified email',unverified,false],['anonymous',anonymous,false],['other user',user,false],['logged out',null,false],['different email case',token('case','admin@example.invalid'),false]]){
  test(`${name}: admin list read and update write`,async()=>{
    assert.equal((await request('app_config/admins',auth)).status,allowed?200:403);
    assert.equal((await request('app_config/update',auth,content)).status,allowed?200:403);
  });
}
test('ordinary user cannot change administrators',async()=>assert.equal((await request('app_config/admins',user,content)).status,403));
test('verified admin can preserve and rewrite the administrator list',async()=>assert.equal((await request('app_config/admins',admin,{fields:{emails:{arrayValue:{values:[{stringValue:'Admin@example.invalid'}]}}}})).status,200));
test('owner keeps backup access; other and anonymous users are denied',async()=>{
  assert.equal((await request('users/alice/backups/kept',user)).status,200);
  assert.equal((await request('users/alice/backups/kept',admin)).status,403);
  assert.equal((await request('users/alice/backups/kept',anonymous)).status,403);
  assert.equal((await request('users/alice/backups/new',user,content)).status,200);
});
test('public update remains readable without authentication',async()=>assert.equal((await request('app_config/update',null)).status,200));
test('existing ChatGPT delegation stays read only and revocation still applies',async()=>{
  const connector=token('connector',undefined,false,'anonymous');
  const grant={fields:{ownerUid:{stringValue:'alice'},connectionId:{stringValue:'pairing'},enabled:{booleanValue:true}}};
  const consent={fields:{connectionId:{stringValue:'pairing'},enabled:{booleanValue:true}}};
  assert.equal((await request('chatgpt_grants/connector','owner',grant)).status,200);
  assert.equal((await request('users/alice/integrations/chatgpt','owner',consent)).status,200);
  assert.equal((await request('users/alice/backups/kept',connector)).status,200);
  assert.equal((await request('users/alice/backups/kept',connector,content)).status,403);
  grant.fields.enabled.booleanValue=false;
  assert.equal((await request('chatgpt_grants/connector','owner',grant)).status,200);
  assert.equal((await request('users/alice/backups/kept',connector)).status,403);
});
