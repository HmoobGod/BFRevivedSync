"""Detached historical account/item extension. No network or writer."""
from dataclasses import asdict
from classified_changes import _decode, _view
from staged import encode,digest,require,hash_ok

CAP=256*1024
CATEGORIES=('ACCOUNT','ITEMS')

def build(checkpoint,pin,base_manifest_sha):
    require(hash_ok(pin) and checkpoint.sha256==pin and hash_ok(base_manifest_sha),'independent source pins')
    replay=_decode(checkpoint,collect=False)
    objects={};refs={}
    for key,prior in sorted(replay.fields.items()):
        if key[0] not in CATEGORIES:continue
        view=_view(key,prior)
        if view['state']!='LAST_RECORDED':view['value']=None
        raw=encode({'key':list(key),'observation':view})
        require(len(raw)<=CAP,'category object cap')
        name=digest(raw)+'.json'
        objects[name]=raw
        refs['/'.join(key)]=name
    manifest=encode(dict(schema='bf-category-extension-v1',anchor=asdict(checkpoint.anchor),
        checkpoint_sha256=pin,base_manifest_sha256=base_manifest_sha,refs=refs,
        coverage='HISTORICAL_PARTIAL',confirmed_removals=None,freshness_verified=False,write_authorized=False))
    require(len(manifest)<=4*1024*1024,'category manifest cap')
    return manifest,objects

def verify(manifest,manifest_pin,objects,checkpoint,checkpoint_pin,base_manifest_sha):
    require(hash_ok(manifest_pin) and digest(manifest)==manifest_pin,'manifest pin')
    expected,expected_objects=build(checkpoint,checkpoint_pin,base_manifest_sha)
    require(manifest==expected and set(objects)==set(expected_objects),'category coverage')
    for name,raw in objects.items():
        require(isinstance(raw,bytes) and len(raw)<=CAP and digest(raw)+'.json'==name and raw==expected_objects[name],'category parity')
    return {'fields':len(objects),'freshness_verified':False,'write_authorized':False}
