#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
# PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
# Forks must keep the torusapps.com credit. See NOTICE.
from pathlib import Path
import subprocess,os
r=Path(__file__).resolve().parents[1];out=r/'tests/host-classes';out.mkdir(exist_ok=True);java=r/'toolchain/jdk/bin/java';javac=r/'toolchain/jdk/bin/javac';cp=os.pathsep.join(str(r/'deps'/n) for n in ['bcprov-jdk18on-1.87.jar','json-20250517.jar']);src=r/'app/src/main/java/com/jonjackson/passvault'

for p in (r/'toolchain/jdk/bin').iterdir():
 if p.is_file():p.chmod(p.stat().st_mode|0o111)
subprocess.run([str(javac),'-source','8','-target','8','-cp',cp,'-d',str(out),*[str(src/(n+'.java')) for n in ['Crypto','Passwords','CsvImport','VaultSchema']],str(r/'tests/SecurityTests.java')],check=True)
subprocess.run([str(java),'-cp',str(out)+os.pathsep+cp,'com.jonjackson.passvault.SecurityTests',str(r/'app/src/main/assets/eff_large_wordlist.txt')],check=True)
