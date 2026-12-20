"""Create a local test kit from an already verified candidate; never publishes or signs."""
from pathlib import Path
import argparse,hashlib,json,re,shutil,zipfile

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
p=argparse.ArgumentParser()
p.add_argument('--candidate',type=Path,required=True)
p.add_argument('--output',type=Path,required=True)
p.add_argument('--dependency-cache',type=Path,required=True)
p.add_argument('--go-source',type=Path,required=True)
a=p.parse_args()
VERSION=json.loads((a.candidate/'COMPONENTS.json').read_text(encoding='utf-8'))['version']
APK='NVVPN-Android-'+VERSION+'.apk'
VALIDATION='VALIDATION-'+VERSION+'.md'
def sha(f):return hashlib.sha256(f.read_bytes()).hexdigest()
if a.output.exists():raise SystemExit('Refusing to replace an existing kit.')

# Fixed own-source allowlist. Never walk the project root, signing, private or build.
own=[]
for directory,extension in [('src','.java'),('res',None),('assets','.txt'),('tools','.java')]:
    for f in sorted((HERE/directory).rglob('*')):
        if f.is_file() and (extension is None or f.suffix==extension):own.append(f)
for name in ('tests/ProfileTest.java','tests/CoreTest.java','AndroidManifest.xml','build.ps1','build.py','package.py','README.md','LICENSE-ANDROID.md',VALIDATION):
    own.append(HERE/name)
for f in own:
    assert f.is_file() and not f.is_symlink()
    assert f.suffix.lower() not in ('.conf','.key','.jks','.dpapi','.pfx','.pem')
    if f.suffix in ('.java','.py','.ps1','.md','.txt','.xml'):
        content=f.read_text(encoding='utf-8-sig')
        assert not re.search(r'(?m)^-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----\s*$',content), 'Private key block: '+f.name

files={f:'platforms/android/'+f.relative_to(HERE).as_posix() for f in own}
files[ROOT/'platforms/download-tools.ps1']='platforms/download-tools.ps1'
files[ROOT/'publication/NVVPN/LICENSE']='publication/NVVPN/LICENSE'

licenses=ROOT/'vendor/licenses'
for f in sorted(licenses.glob('*.txt')):
    if f.name.startswith(('amneziawg-go__','go-runtime-','golang-')):files[f]='vendor/licenses/'+f.name
upstream=ROOT/'platforms/vendor/amneziawg-android'
files[upstream/'COPYING']='platforms/vendor/amneziawg-android/COPYING'
for f in sorted((upstream/'tunnel/tools/libwg-go').iterdir()):
    if f.name in ('api-android.go','jni.c','go.mod','go.sum','Makefile','goruntime-boottime-over-monotonic.diff'):
        files[f]='platforms/vendor/amneziawg-android/tunnel/tools/libwg-go/'+f.name
modules=[('github.com/amnezia-vpn/amneziawg-go/v3','v3.1.20260814','amneziawg-go'),('golang.org/x/crypto','v0.42.0','golang-crypto'),('golang.org/x/net','v0.44.0','golang-net'),('golang.org/x/sys','v0.36.0','golang-sys')]
for module,version,label in modules:
    f=a.dependency_cache/'cache/download'/module/'@v'/(version+'.zip')
    assert f.is_file();files[f]='dependencies/'+label+'-'+version+'.zip'
files[a.go_source]='dependencies/go1.25.0.src.tar.gz'

candidate_names=[APK,'android-manifest.txt','android-manifest.sig','SIGNATURE.txt','COMPONENTS.json','BUILD-RESULT.json','THIRD-PARTY-NOTICES.txt','TERMS.txt','QUICKSTART.txt','COMPONENTS.txt']
for name in candidate_names:assert (a.candidate/name).is_file()
a.output.mkdir(parents=True)
for name in candidate_names:
    shutil.copyfile(a.candidate/name,a.output/name);assert sha(a.candidate/name)==sha(a.output/name)
for name in ('README.md','LICENSE-ANDROID.md',VALIDATION):shutil.copyfile(HERE/name,a.output/name)
source=a.output/('NVVPN-Android-'+VERSION+'-Source.zip')
scope={'license':'GPL-3.0-or-later','scope':'Original NVVPN Android code only. Third-party licenses remain effective. See platforms/android/LICENSE-ANDROID.md.','files':[{'path':files[f],'sha256':sha(f)} for f in own]}
inventory=[{'path':name,'sha256':sha(f),'size':f.stat().st_size} for f,name in files.items()]
with zipfile.ZipFile(source,'x',compression=zipfile.ZIP_DEFLATED,compresslevel=6) as z:
    for f,name in files.items():z.write(f,name)
    z.writestr('ANDROID-SOURCE-SCOPE.json',json.dumps(scope,ensure_ascii=False,indent=2))
    z.writestr('SOURCE-INVENTORY.json',json.dumps(inventory,ensure_ascii=False,indent=2))
with zipfile.ZipFile(source) as z:
    assert z.testzip() is None
    for item in inventory:assert hashlib.sha256(z.read(item['path'])).hexdigest()==item['sha256']
(a.output/'SOURCE-INVENTORY.json').write_text(json.dumps(inventory,ensure_ascii=False,indent=2),encoding='utf-8')
(a.output/'SHA256SUMS.txt').write_text(''.join(sha(f)+'  '+f.name+'\n' for f in sorted(a.output.iterdir()) if f.is_file()),encoding='utf-8')
print(json.dumps({'kit':str(a.output),'files':len(list(a.output.iterdir())),'sourceEntries':len(inventory)+2,'apkSHA256':sha(a.output/APK)},ensure_ascii=False,indent=2))
