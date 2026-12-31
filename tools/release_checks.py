"""Reproduce the checks on E: using the archived local worlds and the offline Gradle cache."""
import os
from pathlib import Path
import subprocess
import sys

base = Path(__file__).resolve().parents[1]
assert base.drive.upper()=='E:' and base.name=='fabric-26.3'
build = base/'build'
tmp = str(base.parents[1]/'.tmp')
env = dict(os.environ, TEMP=tmp, TMP=tmp, TMPDIR=tmp, PYTHONDONTWRITEBYTECODE='1')
gradle = ['pwsh','-NoProfile','-File','gradle-e.ps1']
python = [sys.executable,'-B']
for name, cmd in [
    ('prepare',python+['tools/prepare_upgrade.py']),
    ('long',gradle+['runServer','-PgameTests','-Pendurance']),
    ('build',gradle+['build','classpathFile']),
    ('package',python+['tools/package_local.py']),
    ('knot',python+['tools/packaged_server.py']),
    ('probe',python+['tools/packaged_client.py']),
    ('soak',gradle+['runClient','-Psoak=10']),
    ('reopen',python+['tools/reopen_config.py']),
    ('previous-restore',gradle+['runClient','-Plive=restore']),
    ('reader',gradle+['runClient','-Plive=reader']),
    ('restore',gradle+['runClient','-Plive=restore'])]:
    print('Starting',name,flush=True)
    with (build/(name+'.log')).open('wb') as log, (build/(name+'.err')).open('wb') as err:
        subprocess.run(cmd,cwd=base,env=env,stdout=log,stderr=err,check=True)
subprocess.run(python+['tools/verify_results.py'],cwd=base,env=env,check=True)
