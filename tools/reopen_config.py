"""Final cold start against the isolated upgraded world, with reduced capacity and cycle time."""
import subprocess
from pathlib import Path

base = Path(__file__).resolve().parents[1]
assert base.drive.upper() == 'E:'
run = base/'build/test-save'
assert (run/'ie-test-world.txt').read_text(encoding='utf8').splitlines()[2]=='11'
config = run/'config/immersiveengineering-common.toml'
original = config.read_bytes()
altered = original.replace(b'capacitorStorage = 4000000', b'capacitorStorage = 300000')
assert altered!=original and b'time_multiplier = 1.0' in altered
try:
    altered = altered.replace(b'time_multiplier = 1.0', b'time_multiplier = 0.25')
    config.write_bytes(altered)
    subprocess.run(['pwsh','-NoProfile','-File','gradle-e.ps1','runClient','-Psoak=config'],cwd=base,check=True)
    assert config.read_bytes()==altered, 'Existing custom settings were rewritten'
    print('IE custom TOML PASS unchanged=true')
finally:
    config.write_bytes(original)
