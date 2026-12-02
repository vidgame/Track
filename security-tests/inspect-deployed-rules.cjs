// Read-only production preflight. Never prints credentials or administrator emails.
const fs=require('node:fs/promises');
const path=require('node:path');
const cliRoot=process.argv[2];
if(!cliRoot)throw Error('Pass the installed firebase-tools directory.');
const {configstore}=require(path.join(cliRoot,'lib/configstore.js'));
const {getAccessToken}=require(path.join(cliRoot,'lib/auth.js'));
const project=process.env.FIREBASE_PROJECT_ID;
if(!project)throw Error('FIREBASE_PROJECT_ID requis.');
let stage='credentials';
(async()=>{
  const explicit=process.argv[3]?JSON.parse(await fs.readFile(process.argv[3],'utf8')):null;
  const config=key=>explicit?.[key]??configstore.get(key);
  const credentials=config('tokens');
  if(!credentials?.refresh_token)throw Error('Firebase CLI login unavailable.');
  stage='token refresh';
  const access=await getAccessToken(credentials.refresh_token,config('loginScopes')||credentials.scopes||[]);
  async function read(url,body){
    const r=await fetch(url,{method:body?'POST':'GET',headers:{Authorization:`Bearer ${access.access_token}`,'Content-Type':'application/json'},...(body?{body:JSON.stringify(body)}:{}),signal:AbortSignal.timeout(20000)});
    if(!r.ok)throw Error(`Production read failed (${r.status}) at ${new URL(url).hostname}`);
    return r.json();
  }
  stage='read deployed release';
  const release=await read(`https://firebaserules.googleapis.com/v1/projects/${project}/releases/cloud.firestore`);
  stage='read deployed source';
  const rules=await read(`https://firebaserules.googleapis.com/v1/${release.rulesetName}`);
  const output=path.resolve('output/audit');await fs.mkdir(output,{recursive:true});
  const files=rules.source?.files||[];
  if(files.length!==1)throw Error('Unexpected multi-file deployed ruleset; preserve and review separately.');
  await fs.writeFile(path.join(output,'deployed-rules-before.rules'),files[0].content);
  stage='read admin configuration';
  const admins=await read(`https://firestore.googleapis.com/v1/projects/${project}/databases/(default)/documents/app_config/admins`);
  const emails=(admins.fields?.emails?.arrayValue?.values||[]).map(x=>x.stringValue).filter(Boolean);
  const summary={project,rulesetName:release.rulesetName,adminCount:emails.length,cliAccountIsListed:emails.includes(config('user')?.email),verifiedAdminCount:null};
  try {
    const users=await read(`https://identitytoolkit.googleapis.com/v1/projects/${project}/accounts:lookup`,{email:emails});
    summary.verifiedAdminCount=(users.users||[]).filter(x=>x.emailVerified===true).length;
    summary.unverifiedAdminCount=(users.users||[]).filter(x=>x.emailVerified!==true).length;
    summary.missingAdminCount=emails.length-(users.users||[]).length;
    summary.allAdminEmailsMatchExactly=(users.users||[]).every(x=>emails.includes(x.email));
  }catch{summary.authLookupUnavailable=true;}
  await fs.writeFile(path.join(output,'deployed-admin-check.json'),JSON.stringify(summary,null,2));
  console.log(JSON.stringify(summary));
})().catch(error=>{console.error(`Production preflight unavailable at ${stage}; no production changes made.`);if(error.message?.startsWith('Production read failed'))console.error(error.message);process.exitCode=1;});
