#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
# PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
# Forks must keep the torusapps.com credit. See NOTICE.
from pathlib import Path
import zipfile,shutil,hashlib
VERSION='1.0.4'
root=Path(__file__).resolve().parents[1];dest=root.parent/('deliverables-'+VERSION);dest.mkdir(exist_ok=True)
files=[]
for p in sorted(root.rglob('*')):
 if not p.is_file():continue
 rel=p.relative_to(root)
 if any(x in rel.parts for x in ['__pycache__','host-classes','target']):continue
 if rel.parts[0]=='build' or p.suffix=='.idsig':continue
 if rel.parts[0]=='dist' and p.suffix=='.apk' and p.name!='PassVault_'+VERSION+'.apk':continue
 files.append(p)
outputs=[]
for suffix,private in [('Source',False),('Private_Recovery',True)]:
 name='PassVault_'+VERSION+'_'+suffix+'.zip'
 with zipfile.ZipFile(dest/name,'w',zipfile.ZIP_DEFLATED,compresslevel=6) as z:
  for p in files:
   rel=p.relative_to(root)
   if not private and rel.parts[0] in ('private','toolchain','dist'):continue
   z.write(p,Path('PassVault')/rel)
 outputs.append(dest/name)
for source,name in [(root/('dist/PassVault_'+VERSION+'.apk'),'PassVault_'+VERSION+'.apk'),(root/'docs/PassVault_Handover.md','PassVault_'+VERSION+'_Handover.md'),(root/('docs/PassVault_'+VERSION+'_Error_Review.md'),'PassVault_'+VERSION+'_Error_Review.md')]:
 shutil.copy2(source,dest/name);outputs.append(dest/name)
(dest/'SHA256SUMS.txt').write_text(''.join(hashlib.sha256(p.read_bytes()).hexdigest()+'  '+p.name+'\n' for p in outputs))
for p in outputs:print(p.name,p.stat().st_size)
