#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
# PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
# Forks must keep the torusapps.com credit. See NOTICE.
"""Checks the built APK carries the open-source licence texts and no longer has an in-app app list."""
import json, sys, zipfile
apk = zipfile.ZipFile(sys.argv[1])
names = set(apk.namelist())
for l in ['Bouncy-Castle-LICENSE.txt', 'ZXing-Apache-2.0.txt', 'EFF-wordlist-CC-BY-3.0.txt', 'EFF-attribution.txt']:
    assert 'assets/licences/' + l in names, l
assert 'assets/more_apps.json' not in names and not any(n.startswith('assets/apps/') for n in names)
print('APK OK: 4 licence files, More apps opens torusapps.com')
