// Narrow A1 deployment: no data writes, no ruleset pruning, guarded against source drift.
const fs=require('node:fs/promises');
const path=require('node:path');
const project=process.env.FIREBASE_PROJECT_ID;
if(!project)throw Error('FIREBASE_PROJECT_ID requis.');
const cliRoot=process.argv[2],configPath=process.argv[3];
if(process.argv[4]!=='--apply-approved-a1')throw Error('Explicit approved A1 deployment flag required.');
const {getAccessToken}=require(path.join(cliRoot,'lib/auth.js'));
let stage='preflight';
(async()=>{
  const config=JSON.parse(await fs.readFile(configPath,'utf8'));
  const access=await getAccessToken(config.tokens.refresh_token,config.tokens.scopes||[]);
  const api=`https://firebaserules.googleapis.com/v1`;
  async function call(url,method='GET',body){
    const r=await fetch(url,{method,headers:{Authorization:`Bearer ${access.access_token}`,'Content-Type':'application/json'},...(body?{body:JSON.stringify(body)}:{}),signal:AbortSignal.timeout(30000)});
    if(!r.ok)throw Error(`API status ${r.status}`);return r.json();
  }
  const releasePath=`${api}/projects/${project}/releases/cloud.firestore`;
  const previous=await call(releasePath);
  const source=await call(`${api}/${previous.rulesetName}`);
  const saved=await fs.readFile('output/audit/deployed-rules-before.rules','utf8');
  if(source.source.files.length!==1||source.source.files[0].content!==saved)throw Error('Deployed rules changed since review.');
  const candidate=await fs.readFile('firestore.rules','utf8');
  const expected=saved.replace('return signedIn()\n        && request.auth.token.email != null',"return signedIn()\n        && request.auth.token.firebase.sign_in_provider != 'anonymous'\n        && request.auth.token.email_verified == true\n        && request.auth.token.email != null")
    .replace("allow read: if signedIn() && request.auth.token.firebase.sign_in_provider != 'anonymous';",'allow get: if isAdminEmail();');
  if(candidate!==expected||!candidate.includes('email_verified == true'))throw Error('Unexpected change outside A1.');
  const admins=await call(`https://firestore.googleapis.com/v1/projects/${project}/databases/(default)/documents/app_config/admins`);
  const emails=(admins.fields?.emails?.arrayValue?.values||[]).map(x=>x.stringValue).filter(Boolean);
  const lookup=await call(`https://identitytoolkit.googleapis.com/v1/projects/${project}/accounts:lookup`,'POST',{email:emails});
  const users=lookup.users||[];
  if(!emails.length||users.length!==emails.length||users.some(u=>!u.emailVerified||!emails.includes(u.email)))throw Error('Existing administrator compatibility not verified.');
  const files=[{name:'firestore.rules',content:candidate}];
  stage='compile candidate';
  const test=await call(`${api}/projects/${project}:test`,'POST',{source:{files}});
  if((test.issues||[]).some(x=>x.severity==='ERROR'))throw Error('Rules compilation failed.');
  const latest=await call(releasePath);
  if(latest.rulesetName!==previous.rulesetName)throw Error('Concurrent rules release changed.');
  stage='create ruleset';
  const next=await call(`${api}/projects/${project}/rulesets`,'POST',{source:{files}});
  const receipt={project,previousRuleset:previous.rulesetName,nextRuleset:next.name,adminCompatibilityVerified:true,applied:false};
  await fs.writeFile('output/audit/admin-rules-deployment.json',JSON.stringify(receipt,null,2));
  stage='activate ruleset';
  await call(releasePath,'PATCH',{release:{name:`projects/${project}/releases/cloud.firestore`,rulesetName:next.name}});
  const current=await call(releasePath);
  if(current.rulesetName!==next.name)throw Error('Release verification failed.');
  receipt.applied=true;receipt.verifiedAt=new Date().toISOString();
  await fs.writeFile('output/audit/admin-rules-deployment.json',JSON.stringify(receipt,null,2));
  console.log(JSON.stringify(receipt));
})().catch(error=>{console.error(`A1 deployment stopped at ${stage}: ${error.message}. Check deployment receipt before retrying.`);process.exitCode=1;});
