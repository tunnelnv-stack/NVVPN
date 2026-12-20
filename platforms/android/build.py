"""Build the small native-API Android client using pinned SDK tools; no Gradle or cloud build."""
from pathlib import Path
import argparse, hashlib, json, os, shutil, struct, subprocess, time, zipfile
import re
import xml.etree.ElementTree as ET

parser=argparse.ArgumentParser()
parser.add_argument('--output',type=Path)
parser.add_argument('--compile-only',action='store_true')
parser.add_argument('--diagnostic',action='store_true')
args=parser.parse_args()

ROOT=Path(__file__).resolve().parent
manifest_root=ET.parse(ROOT/'AndroidManifest.xml').getroot()
VERSION=manifest_root.attrib['{http://schemas.android.com/apk/res/android}versionName']
CODE=int(manifest_root.attrib['{http://schemas.android.com/apk/res/android}versionCode'])
TOOLS=ROOT.parent/'tools'
JDK=next((TOOLS/'jdk').glob('jdk-*'))
SDK=TOOLS/'build-tools'/'android-16'
PLATFORM=TOOLS/'platform'/'android-36'/'android.jar'
BUILD=ROOT/'build'/(time.strftime('%Y%m%d-%H%M%S')+'-'+str(os.getpid()))
BUILD.mkdir(parents=True)
RELEASE=args.output or ROOT.parents[1]/'release'/('android-'+VERSION+('-diagnostic' if args.diagnostic else ''))
RELEASE.mkdir(parents=True,exist_ok=True)
output=RELEASE/('NVVPN-Android-'+VERSION+('-diagnostic' if args.diagnostic else '')+'.apk')
if output.exists(): raise SystemExit('Refusing to overwrite a prepared APK. Choose --output.')

def run(*args):
    subprocess.run([str(a) for a in args],check=True,cwd=ROOT)

def sha(path): return hashlib.sha256(path.read_bytes()).hexdigest()

apk=TOOLS/'amneziawg-official.apk'
assert sha(apk)=='74f109a948f012e8b90b4055e98bb9bee77bbb8e5d0fe7d5a057dd9698009697'
java=JDK/'bin/java.exe'
signer=SDK/'lib/apksigner.jar'
run(java,'-jar',signer,'verify','--verbose','--print-certs',apk)

assets=BUILD/'assets'; assets.mkdir()
licenses=ROOT.parents[1]/'vendor/licenses'
notice='\n\n'.join(p.name+'\n'+p.read_text(encoding='utf-8-sig') for p in sorted(licenses.glob('*.txt')) if p.name.startswith(('amneziawg-go__','go-runtime-','golang-')))
android_license=(ROOT.parent/'vendor/amneziawg-android/COPYING').read_text(encoding='utf-8')
(assets/'THIRD-PARTY-NOTICES.txt').write_text('NVVPN Android '+VERSION+'\n\nAmneziaWG Android JNI bridge: Apache-2.0\nOfficial source https://github.com/amnezia-vpn/amneziawg-android\n\n'+android_license+'\n\n'+notice+'\n\nCopyright (C) 2026 NVVPN contributors. Original NVVPN Android code and artwork: GPL-3.0-or-later (scope: see COMPONENTS.txt).\n'+(ROOT.parents[1]/'publication/NVVPN/LICENSE').read_text(encoding='utf-8'),encoding='utf-8')
for name in ('TERMS.txt','QUICKSTART.txt','COMPONENTS.txt'):
    shutil.copyfile(ROOT/'assets'/name,assets/name)

generated=BUILD/'generated'; generated.mkdir()
classes=BUILD/'classes'; classes.mkdir()
testclasses=BUILD/'tests'; testclasses.mkdir()
reszip=BUILD/'resources.zip'
unsigned=BUILD/'unsigned.apk'
manifest=BUILD/'AndroidManifest.xml'
manifest_text=(ROOT/'AndroidManifest.xml').read_text(encoding='utf-8')
if args.diagnostic:
    manifest_text=manifest_text.replace('package="net.finlandvpn.client"','package="net.finlandvpn.client.diagnostic"').replace('net.finlandvpn.client.updates','net.finlandvpn.client.diagnostic.updates').replace('android:name=".','android:name="net.finlandvpn.client.').replace('android:label="NVVPN"','android:label="NVVPN · диагностика"')
manifest.write_text(manifest_text,encoding='utf-8')
run(SDK/'aapt2.exe','compile','--dir',ROOT/'res','-o',reszip)
run(SDK/'aapt2.exe','link','-I',PLATFORM,'--manifest',manifest,'--custom-package','net.finlandvpn.client','--java',generated,'-A',assets,'-o',unsigned,reszip)
(generated/'BuildConfig.java').write_text('package net.finlandvpn.client; final class BuildConfig { static final String VERSION="'+VERSION+'"; static final int CODE='+str(CODE)+'; static final boolean DIAGNOSTIC='+str(args.diagnostic).lower()+'; }',encoding='utf-8')
sources=list((ROOT/'src').rglob('*.java'))+list(generated.rglob('*.java'))
argfile=BUILD/'sources.txt'
argfile.write_text('\n'.join('"'+str(p).replace('\\','/')+'"' for p in sources),encoding='utf-8')
run(JDK/'bin/javac.exe','--release','8','-encoding','UTF-8','-classpath',PLATFORM,'-d',classes,'@'+str(argfile))
tests=[ROOT/'tests'/name for name in ('ProfileTest.java','CoreTest.java')]
run(JDK/'bin/javac.exe','--release','8','-encoding','UTF-8','-classpath',classes,'-d',testclasses,*tests)
test_counts={}
for test in ('ProfileTest','CoreTest'):
    result=subprocess.run([str(java),'-cp',str(classes)+os.pathsep+str(testclasses),'net.finlandvpn.client.'+test],check=True,cwd=ROOT,capture_output=True,text=True)
    print(result.stdout,end='')
    match=re.search(r'checks passed: (\d+)',result.stdout)
    if not match:raise RuntimeError('Missing test count: '+test)
    test_counts[test]=int(match.group(1))

jar=BUILD/'classes.jar'
with zipfile.ZipFile(jar,'w') as z:
    for f in classes.rglob('*.class'): z.write(f,f.relative_to(classes).as_posix())
dex=BUILD/'dex';dex.mkdir()
run(java,'-cp',SDK/'lib/d8.jar','com.android.tools.r8.D8','--release','--min-api','26','--lib',PLATFORM,'--output',dex,jar)

libraries=[]
with zipfile.ZipFile(apk) as source,zipfile.ZipFile(unsigned,'a') as dest:
    for n in source.namelist():
        if n.startswith('lib/') and n.endswith('/libwg-go.so'):
            b=source.read(n)
            required=[b'Java_org_amnezia_awg_GoBackend_'+x for x in (b'awgTurnOn',b'awgTurnOff',b'awgGetConfig',b'awgGetSocketV4',b'awgGetSocketV6',b'awgVersion')]
            assert all(x in b for x in required), 'Native JNI ABI mismatch'
            assert all(x in b for x in (b'header_protection_key',b'random_trailers',b'disable_cookies'))
            assert b[:4]==b'\x7fELF' and b[5]==1
            is64=b[4]==2
            phoff=struct.unpack_from('<Q' if is64 else '<I',b,32 if is64 else 28)[0]
            entsize,num=struct.unpack_from('<HH',b,54 if is64 else 42)
            for i in range(num):
                off=phoff+i*entsize
                if struct.unpack_from('<I',b,off)[0]==1:
                    align=struct.unpack_from('<Q' if is64 else '<I',b,off+(48 if is64 else 28))[0]
                    assert align>=16384, 'Native library lacks 16 KB page alignment: '+n
            dest.writestr(n,b,compress_type=zipfile.ZIP_STORED)
            libraries.append({'path':n,'sha256':hashlib.sha256(b).hexdigest()})
    assert len(libraries)==4
    for f in dex.glob('*.dex'):dest.write(f,f.name,compress_type=zipfile.ZIP_DEFLATED)

aligned=BUILD/'aligned.apk'
run(SDK/'zipalign.exe','-f','-P','16','4',unsigned,aligned)
if args.compile_only:
    print('COMPILE_ONLY (not an installable signed release):',aligned)
    (RELEASE/'compile-result.json').write_text(json.dumps({'aligned':str(aligned),'build':str(BUILD),'sha256':sha(aligned),'nativeLibraries':libraries},indent=2),encoding='utf-8')
    raise SystemExit(0)
keystore=ROOT/'signing/finlandvpn-release.jks'
alias='finlandvpn'
if args.diagnostic:
    # Separate, disposable certificate and applicationId; never accesses the release key.
    import secrets
    os.environ['FINLAND_SIGNING_PASSWORD']=secrets.token_urlsafe(32)
    keystore=BUILD/'diagnostic.jks';alias='diagnostic'
    run(JDK/'bin/keytool.exe','-genkeypair','-alias',alias,'-keyalg','RSA','-keysize','3072','-validity','30','-keystore',keystore,'-storetype','JKS','-storepass:env','FINLAND_SIGNING_PASSWORD','-keypass:env','FINLAND_SIGNING_PASSWORD','-dname','CN=NVVPN Diagnostic Only','-noprompt')
run(java,'-jar',signer,'sign','--ks',keystore,'--ks-key-alias',alias,'--ks-pass','env:FINLAND_SIGNING_PASSWORD','--key-pass','env:FINLAND_SIGNING_PASSWORD','--out',output,aligned)
run(java,'-jar',signer,'verify','--verbose','--print-certs',output)
verification=subprocess.run([str(java),'-jar',str(signer),'verify','--verbose','--print-certs',str(output)],check=True,capture_output=True,text=True)
cert=re.search(r'Signer #1 certificate SHA-256 digest: ([0-9a-f]+)',verification.stdout).group(1)
if not args.diagnostic:
    assert cert=='51623108a6fbb78802ce47a52d60838ff0b1813d02d4b89656b0c3e7a2a7a446', 'Release signing identity changed'
(RELEASE/'SIGNATURE.txt').write_text(verification.stdout,encoding='utf-8')
run(SDK/'zipalign.exe','-c','-P','16','4',output)
run(SDK/'aapt2.exe','dump','badging',output)
(RELEASE/'SHA256SUMS.txt').write_text(sha(output)+'  '+output.name+'\n',encoding='ascii')
(RELEASE/'COMPONENTS.json').write_text(json.dumps({'version':VERSION,'versionCode':CODE,'diagnostic':args.diagnostic,'applicationId':'net.finlandvpn.client'+('.diagnostic' if args.diagnostic else ''),'certificateSHA256':cert,'officialEngineApkSHA256':sha(apk),'nativeLibraries':libraries},indent=2)+'\n',encoding='utf-8')
shutil.copyfile(assets/'THIRD-PARTY-NOTICES.txt',RELEASE/'THIRD-PARTY-NOTICES.txt')
for name in ('TERMS.txt','QUICKSTART.txt','COMPONENTS.txt'):shutil.copyfile(assets/name,RELEASE/name)
# Verify an explicit APK file allowlist, not just .gitignore.
with zipfile.ZipFile(output) as package:
    for name in package.namelist():
        allowed=name in ('AndroidManifest.xml','resources.arsc') or name.startswith(('res/','META-INF/')) or name in ('assets/THIRD-PARTY-NOTICES.txt','assets/TERMS.txt','assets/QUICKSTART.txt','assets/COMPONENTS.txt') or name in [n['path'] for n in libraries] or (name.startswith('classes') and name.endswith('.dex'))
        assert allowed, 'Unexpected APK entry: '+name
        assert not name.lower().endswith(('.conf','.key','.jks','.dpapi','.java','.class'))
        assert 'ProfileTest' not in name
        if name.endswith('.dex'):
            assert b'Lnet/finlandvpn/client/ProfileTest;' not in package.read(name)
            assert b'Lnet/finlandvpn/client/CoreTest;' not in package.read(name)
if not args.diagnostic:
    issued=int(time.time())
    envelope='NVVPN-ANDROID-UPDATE-1\nrepository=tunnelnv-stack/NVVPN\napplicationId=net.finlandvpn.client\nplatform=android\nchannel=android-preview\nversion='+VERSION+'\nversionCode='+str(CODE)+'\nsequence='+str(CODE)+'\nissued='+str(issued)+'\nexpires='+str(issued+180*86400)+'\nsize='+str(output.stat().st_size)+'\nsha256='+sha(output)+'\nfile='+output.name+'\n'
    metadata=RELEASE/'android-manifest.txt';metadata.write_bytes(envelope.encode('utf-8'))
    signingclasses=BUILD/'publisher';signingclasses.mkdir()
    run(JDK/'bin/javac.exe','--release','8','-encoding','UTF-8','-d',signingclasses,ROOT/'tools/SignManifest.java')
    run(java,'-cp',signingclasses,'SignManifest',keystore,metadata,RELEASE/'android-manifest.sig')
(RELEASE/'BUILD-RESULT.json').write_text(json.dumps({'build':str(BUILD),'version':VERSION,'certificateSHA256':cert,'apkSHA256':sha(output),'profileTests':test_counts['ProfileTest'],'coreTests':test_counts['CoreTest'],'physicalDeviceTest':'NOT TESTED'},indent=2),encoding='utf-8')
print('Build directory:',BUILD)
print('Built:',output,'\nSHA256:',sha(output))
