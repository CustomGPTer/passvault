#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
# PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
# Forks must keep the torusapps.com credit. See NOTICE.
"""Build and sign the release APK. No Gradle.

Needs toolchain/ (jdk, sdk/build-tools/37.0.0, sdk/platforms/android-37.2, ecj-3.42.0.jar; see the handover)
and private/passvault-release.jks with private/signing-password.txt (the keystore password on one line).
"""
from pathlib import Path
import os, subprocess, zipfile, shutil, hashlib
ROOT=Path(__file__).resolve().parents[1];TC=ROOT/'toolchain';BT=TC/'sdk/build-tools/37.0.0';JAVA=TC/'jdk/bin/java';PLATFORM=TC/'sdk/platforms/android-37.2/android.jar'
ENV=os.environ.copy();ENV['JAVA_HOME']=str(TC/'jdk');ENV['PATH']=str(TC/'jdk/bin')+os.pathsep+ENV.get('PATH','')
def run(*a):subprocess.run([str(x) for x in a],check=True,env=ENV)
def build():
    for folder in (TC/'jdk/bin',BT):
        for p in folder.iterdir():
            if p.is_file() and p.suffix=='' and os.access(p,os.W_OK):p.chmod(p.stat().st_mode|0o111)
    out=ROOT/'build';shutil.rmtree(out,ignore_errors=True);(out/'classes').mkdir(parents=True);(out/'generated').mkdir()
    src=ROOT/'app/src/main';run(BT/'aapt2','compile','--dir',src/'res','-o',out/'res.zip')
    run(BT/'aapt2','link','-o',out/'resources.apk','--manifest',src/'AndroidManifest.xml','-I',PLATFORM,'--java',out/'generated','--min-sdk-version','30','--target-sdk-version','35','-A',src/'assets',out/'res.zip')
    deps=[ROOT/'deps/bcprov-jdk18on-1.87.jar',ROOT/'deps/zxing-core-3.5.4.jar'];cp=os.pathsep.join(map(str,[PLATFORM]+deps))
    sources=sorted((src/'java').rglob('*.java'))+sorted((out/'generated').rglob('*.java'))
    run(JAVA,'-jar',TC/'ecj-3.42.0.jar','-1.8','-encoding','UTF-8','-nowarn','-classpath',cp,'-d',out/'classes',*sources)
    with zipfile.ZipFile(out/'classes.jar','w') as z:
        for p in (out/'classes').rglob('*.class'):z.write(p,p.relative_to(out/'classes'))
    # Shrink the cryptography and QR libraries, preserving app and manifest entry points.
    rules=ROOT/'tools/r8-rules.pro'
    run(JAVA,'-Xmx2g','-cp',BT/'lib/d8.jar','com.android.tools.r8.R8','--release','--min-api','30','--lib',PLATFORM,'--pg-conf',rules,'--output',out,out/'classes.jar',*deps)
    shutil.copyfile(out/'resources.apk',out/'unsigned.apk')
    with zipfile.ZipFile(out/'unsigned.apk','a',compression=zipfile.ZIP_DEFLATED) as z:
        for p in out.glob('classes*.dex'):z.write(p,p.name)
    run(BT/'zipalign','-f','-P','16','4',out/'unsigned.apk',out/'aligned.apk')
    final=ROOT/'dist/PassVault_1.0.4.apk';final.parent.mkdir(exist_ok=True)
    run(JAVA,'-jar',BT/'lib/apksigner.jar','sign','--ks',ROOT/'private/passvault-release.jks','--ks-key-alias','passvault','--ks-pass','file:'+str(ROOT/'private/signing-password.txt'),'--v1-signing-enabled','true','--v2-signing-enabled','true','--v3-signing-enabled','true','--out',final,out/'aligned.apk')
    run(JAVA,'-jar',BT/'lib/apksigner.jar','verify','--verbose','--print-certs',final)
    run(BT/'zipalign','-c','-P','16','4',final)
    (ROOT/'dist/SHA256SUMS.txt').write_text(hashlib.sha256(final.read_bytes()).hexdigest()+'  '+final.name+'\n')
    print('BUILT',final)
if __name__=='__main__':build()
