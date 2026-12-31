"""Stage disposable copies of existing, pre-upgrade test saves without compiling old releases."""
from pathlib import Path
from shutil import copytree, ignore_patterns
from time import time_ns

build = Path(__file__).resolve().parents[1]/'build'
assert build.drive.upper()=='E:'
alpha = build/'test-save'
beta = build/'test-live'
archive = build/'previous-release1'
name = 'IE-upgrade-'+str(time_ns())
for folder, fixture, marker, suffix in [
        (alpha,build/'previous-alpha2/seed-world','ie-test-world.txt','105\n1\n'),
        (beta,build/'previous-beta1/live-world','ie-live.txt','136\n')]:
    assert (fixture/'level.dat').is_file() and not any(p.is_symlink() for p in fixture.rglob('*'))
    dest = folder/'saves'/name
    assert dest.resolve().is_relative_to(build.resolve())
    copytree(fixture,dest,ignore=ignore_patterns('session.lock'))
    (folder/marker).write_text(name+'\n'+suffix,encoding='utf8')
    print('Prepared',fixture.name,'in',folder.name,name)

# The restore test itself opens a fresh copy, never the original flushed snapshot.
previous = (archive/'ie-flush.txt').read_text('utf8')
snapshot = (beta/'saves'/previous.splitlines()[0]).resolve()
assert snapshot.parent == (beta/'saves').resolve() and (snapshot/'level.dat').is_file()
(beta/'ie-flush.txt').write_text(previous,encoding='utf8')
print('Selected previous release snapshot',snapshot.name)
