#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
# PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
# Forks must keep the torusapps.com credit. See NOTICE.
"""Run optional Robolectric device-simulation tests (Maven + network needed initially)."""
from pathlib import Path
import os,subprocess,urllib.parse,tempfile,xml.etree.ElementTree as E,zipfile,io
r=Path(__file__).resolve().parents[1];env=os.environ.copy();env['JAVA_HOME']=str(r/'toolchain/jdk');env['PATH']=str(r/'toolchain/jdk/bin')+os.pathsep+env.get('PATH','');args=[]
u=urllib.parse.urlparse(env.get('HTTPS_PROXY',env.get('https_proxy','')))
if u.hostname:
 s=E.Element('settings');ps=E.SubElement(s,'proxies');p=E.SubElement(ps,'proxy')
 for k,v in [('id','network'),('active','true'),('protocol','http'),('host',u.hostname),('port',str(u.port or 80)),('username',u.username or ''),('password',u.password or '')]:E.SubElement(p,k).text=v
 fd,path=tempfile.mkstemp(prefix='passvault-maven-',suffix='.xml');os.close(fd);E.ElementTree(s).write(path);args=['-s',path]
 env['JAVA_TOOL_OPTIONS']=env.get('JAVA_TOOL_OPTIONS','')+' -Dhttps.proxyHost='+u.hostname+' -Dhttps.proxyPort='+str(u.port or 80)+' -Dhttp.proxyHost='+u.hostname+' -Dhttp.proxyPort='+str(u.port or 80)
mvn=env.get('PASSVAULT_MAVEN','/tmp/apache-maven-3.9.11/bin/mvn')
try:
 subprocess.run([mvn,*args,'-U','-B','-f',str(r/'tests/pom.xml'),'test-compile'],env=env,check=True)
 target=r/'tests/target/test-classes';target.mkdir(parents=True,exist_ok=True)
 for aar in (Path.home()/'.m2/repository/androidx').rglob('*.aar'):
  with zipfile.ZipFile(aar) as z:
   if 'classes.jar' in z.namelist():
    with zipfile.ZipFile(io.BytesIO(z.read('classes.jar'))) as jar:jar.extractall(target)
 result=subprocess.run([mvn,*args,'-B','-f',str(r/'tests/pom.xml'),'test'],env=env);raise SystemExit(result.returncode)
finally:
 if u.hostname:os.unlink(path)
