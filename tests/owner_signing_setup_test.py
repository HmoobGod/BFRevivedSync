"""Synthetic local key and simulated gh; never calls GitHub or uses owner credentials."""
import os, pathlib, tempfile, subprocess, re, json, pexpect, hashlib
SCRIPT=pathlib.Path(__file__).resolve().parents[1]/'scripts/owner-signing-setup.sh'
N=0
def check(b):
    global N
    assert b, N
    N+=1
with tempfile.TemporaryDirectory() as t:
    root=pathlib.Path(t); home=root/'home'; home.mkdir(); bindir=root/'bin'; bindir.mkdir(); state=root/'state.json'; state.write_text('{}')
    password='fixture-only-pass-123'
    gh=bindir/'gh'; gh.write_text('''#!/usr/bin/env python3
import sys,os,json,base64,hashlib
from pathlib import Path
p=Path(os.environ['MOCK_STATE']); d=json.loads(p.read_text()); a=sys.argv[1:]
if a[0]=='api':
 print(d.get('policy','true') if 'deployment-branch-policies' not in a[3] else d.get('branch','main\\tbranch'))
elif a[:2]==['variable','list']: print(d.get('pin',''))
elif a[:2]==['variable','get']: print(d.get('pin',''))
elif a[:2]==['secret','list']: print('\\n'.join(d.get('secrets',{})))
elif a[:2]==['variable','set']: d['pin']=sys.stdin.read(); d['writes']=d.get('writes',0)+1; p.write_text(json.dumps(d))
elif a[:2]==['secret','set']:
 v=sys.stdin.read(); d.setdefault('secrets',{})[a[2]]=hashlib.sha256(v.encode()).hexdigest(); d['writes']=d.get('writes',0)+1; p.write_text(json.dumps(d))
else: sys.exit(9)
'''); gh.chmod(0o700)
    env={**os.environ,'HOME':str(home),'PATH':str(bindir)+os.pathsep+os.environ['PATH'],'MOCK_STATE':str(state)}
    def run(mode, pw=password, confirm=password, consent=None):
        c=pexpect.spawn('bash',[str(SCRIPT),mode],env=env,encoding='utf-8',timeout=35)
        output=''
        while True:
            i=c.expect(['Keystore password[^:]*: ', 'Confirm password: ', 'Type UPLOAD[^:]*: ',pexpect.EOF]); output+=c.before
            if i==3:break
            c.sendline([pw,confirm,consent or 'CANCEL'][i])
        c.close(); check(password not in output); return c.exitstatus,output
    rc,out=run('init',confirm='wrong'); check(rc!=0); check(not (home/'.bf-revived-sync-signing').exists())
    rc,out=run('init'); check(rc==0); check('Package: com.hmoobgod.bfrevivedsync' in out)
    pin=re.search(r'SHA-256: ([0-9a-f]{64})',out).group(1); check(bool(re.search(r'SHA-1: (?:[0-9A-F]{2}:){19}[0-9A-F]{2}',out)))
    keydir=home/'.bf-revived-sync-signing'; key=keydir/'owner.p12'; old=hashlib.sha256(key.read_bytes()).hexdigest(); check((keydir/'certificate.sha256').read_text().strip()==pin);check(json.loads(state.read_text())=={})
    rc,out=run('init');check(rc!=0);check(hashlib.sha256(key.read_bytes()).hexdigest()==old)
    rc,out=run('fingerprints');check(rc==0);check(pin in out)
    rc,out=run('fingerprints',pw='wrong-password-123');check(rc!=0);check(hashlib.sha256(key.read_bytes()).hexdigest()==old)
    rc,out=run('configure-ci',consent='CANCEL');check(rc!=0);check(json.loads(state.read_text())=={})
    state.write_text(json.dumps({'policy':'false'}));rc,out=run('configure-ci',consent='UPLOAD');check(rc!=0);check('writes' not in json.loads(state.read_text()))
    state.write_text(json.dumps({'branch':'*\tbranch'}));rc,out=run('configure-ci',consent='UPLOAD');check(rc!=0);check('writes' not in json.loads(state.read_text()))
    state.write_text(json.dumps({'pin':'0'*64}));rc,out=run('configure-ci',consent='UPLOAD');check(rc!=0);check('writes' not in json.loads(state.read_text()))
    state.write_text(json.dumps({'secrets':{'BF_SIGNING_ALIAS':'fixture'}}));rc,out=run('configure-ci',consent='UPLOAD');check(rc!=0);check('writes' not in json.loads(state.read_text()))
    state.write_text('{}');rc,out=run('configure-ci',consent='UPLOAD');check(rc==0); d=json.loads(state.read_text());check(d['pin']==pin);check(d['writes']==5);check(len(d['secrets'])==4);check(d['secrets']['BF_SIGNING_STORE_PASSWORD']==hashlib.sha256(password.encode()).hexdigest());check(d['secrets']['BF_SIGNING_KEY_B64']==hashlib.sha256(__import__('base64').b64encode(key.read_bytes())).hexdigest());check('verified' in out)
    rc,out=run('configure-ci',consent='UPLOAD');check(rc==0);check(json.loads(state.read_text())['writes']==10);check(hashlib.sha256(key.read_bytes()).hexdigest()==old)
    (keydir/'certificate.sha256').write_text('0'*64);rc,out=run('configure-ci',consent='UPLOAD');check(rc!=0);check(json.loads(state.read_text())['writes']==10)
print(f'{N}/{N} owner signing setup checks PASS (disposable key + fake GitHub CLI)')
