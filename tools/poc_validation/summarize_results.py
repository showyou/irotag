#!/usr/bin/env python3
from pathlib import Path
import hashlib,json,re,xml.etree.ElementTree as ET
ROOT=Path(__file__).resolve().parents[2]
OUT=ROOT/'verification'
report=OUT/'poc-test-summary.json'; report.unlink(missing_ok=True)
badging=(OUT/'apk-badging.txt').read_text()
version=re.search(r"versionName='([^']+)'",badging).group(1)
version_code=int(re.search(r"versionCode='([^']+)'",badging).group(1))
assert 'BUILD SUCCESSFUL' in (OUT/f'build-{version}.log').read_text()
suites=[]
for path in sorted((ROOT/'app/build/test-results/testDebugUnitTest').glob('TEST-*.xml')):
 s=ET.parse(path).getroot(); suites.append({'name':s.get('name'),**{k:int(s.get(k,0)) for k in ['tests','failures','errors','skipped']}})
assert suites
counts={k:sum(s[k] for s in suites) for k in ['tests','failures','errors','skipped']}
assert counts['tests']>0 and counts['failures']==counts['errors']==counts['skipped']==0
issues=ET.parse(ROOT/'app/build/reports/lint-results-debug.xml').getroot().findall('issue')
lint={'errors':sum(i.get('severity') in ['Error','Fatal'] for i in issues),'warnings':sum(i.get('severity')=='Warning' for i in issues)}
assert lint['errors']==lint['warnings']==0
apk=ROOT/'app/build/outputs/apk/debug/app-debug.apk'; digest=hashlib.sha256(apk.read_bytes()).hexdigest()
assert digest in (OUT/'security-results.txt').read_text()
label='certificate SHA-256 digest: '
def cert(name): return next(line.split(label,1)[1] for line in (OUT/name).read_text().splitlines() if label in line)
assert cert('apk-signature.txt')==cert('previous-signature.txt')
assert 'All 57600 reconstructed color IDs equal prepared portrait' in (OUT/'portrait-wire-roundtrip.txt').read_text()
result={'version':version,'versionCode':version_code,'suites':suites,'totals':counts,'lint':lint,
'apk':{'bytes':apk.stat().st_size,'sha256':digest,'signer_sha256':cert('apk-signature.txt'),'same_signer_as_0_2_0':True},
'portrait':json.loads((ROOT/'artwork/generated/portrait.json').read_text()),
'wire_roundtrip':'128 packets / 16 native-decoded blocks / 57600 pixels match',
'previous_0_2_0_device_result':'USER REPORTED transfer/display success; photo shows vertical inversion',
'previous_0_3_0_device_result':'USER REPORTED transfer success; photo shows upright image; colors judged dull',
'previous_0_5_0_device_result':'USER REPORTED embedded Saturation 1.8 transfer success',
'local_image_wire':json.loads((OUT/'local-image-roundtrip.json').read_text()),
'edited_image_wire':json.loads((OUT/'edited-image-roundtrip.json').read_text()),
'quantized_image_wire':json.loads((OUT/'quantized-image-roundtrip.json').read_text()),
'quantization_contract':'NEW INPUT DEFAULT OFF; dither default OFF; re-edit restores per-image explicit accepted choice; original unmodified',
'current_device_result':'NOT RUN; Android picker/BitmapFactory, crop/optional-quantization editor gestures/rotation/low-memory, installation, NFC and panel colors await device review'}
report.write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n')
print(json.dumps(result,ensure_ascii=False,indent=2))
