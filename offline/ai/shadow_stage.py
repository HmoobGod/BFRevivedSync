"""Detached historical shadow preparation. Read-only callbacks, no Drive writer.

The caller supplies independent trusted pins, local bytes, and verified remote
readback bytes by exact file ID. A plan is not a publication receipt. The
returned complete wrapper remains historical, detached and write-disabled.
"""
import re
from grouped_verify import full, shape, parse, CAP
from staged import encode, digest, require, hash_ok

ID = re.compile(r'[A-Za-z0-9_-]{15,200}\Z')
WRAPPER_FIELDS = {'schema','scope','freshness_verified','write_authorized','manifest','manifest_sha256','drive_ids'}

def verified_mapping(raw, wrapper_sha, manifest_raw, manifest_sha, revision, trusted, read_remote):
    require(hash_ok(wrapper_sha) and isinstance(raw, bytes) and len(raw) <= CAP and digest(raw) == wrapper_sha, 'pinned mirror')
    m = shape(manifest_raw, manifest_sha, revision, trusted)
    w = parse(raw)
    require(isinstance(w,dict) and set(w)==WRAPPER_FIELDS and w['schema']=='bf-grouped-historical-connector-mirror-v1' and w['scope']=='PARTIAL_HISTORICAL_ONLY' and w['freshness_verified'] is False and w['write_authorized'] is False and w['manifest_sha256']==manifest_sha and encode(w['manifest'])==manifest_raw, 'mirror identity/scope')
    mapping = w['drive_ids']; validate_ids(mapping,m)
    for f, fid in sorted(mapping.items()):
        check_bytes(read_remote(fid,m['objects'][f]),f,m['objects'][f])
    return dict(mapping)

def validate_ids(mapping,m):
    require(isinstance(mapping,dict) and set(mapping)<=set(m['objects']) and all(isinstance(v,str) and ID.fullmatch(v) for v in mapping.values()),'mapping IDs')
    require(len(set(mapping.values()))==len(mapping),'duplicate file ID')

def check_bytes(b,f,n):
    require(isinstance(b,bytes) and len(b)==n and digest(b)+'.json'==f,'object readback')
    return b

def prepare(manifest_raw, manifest_sha, revision, trusted, read_local, mapping, read_remote):
    m = shape(manifest_raw,manifest_sha,revision,trusted)
    # Verify source table/index coverage before calculating any stage work.
    full(manifest_raw,manifest_sha,revision,trusted,read_local)
    validate_ids(mapping,m)
    for f,fid in sorted(mapping.items()):check_bytes(read_remote(fid,m['objects'][f]),f,m['objects'][f])
    missing=sorted(set(m['objects'])-set(mapping))
    return {'schema':'bf-shadow-stage-plan-v1','scope':'DETACHED_HISTORICAL_ONLY','revision':revision,'manifest_sha256':manifest_sha,'freshness_verified':False,'write_authorized':False,'reused':dict(sorted(mapping.items())),'missing':[{ 'object':f,'bytes':m['objects'][f]} for f in missing],'object_count':len(m['objects']),'missing_bytes':sum(m['objects'][f] for f in missing)}

def finish(manifest_raw,manifest_sha,revision,trusted,mapping,read_remote):
    """Return a detached historical wrapper after FULL remote byte + table proof.

    No active-pointer update. No network create/update/delete method here.
    Caller must ensure remote readback has an independently authorized origin.
    """
    m=shape(manifest_raw,manifest_sha,revision,trusted);validate_ids(mapping,m)
    require(set(mapping)==set(m['objects']),'incomplete shadow mapping')
    full(manifest_raw,manifest_sha,revision,trusted,lambda f,n:check_bytes(read_remote(mapping[f],n),f,n))
    # Keep the existing reader-compatible historical scope label; it does not
    # imply that a complete mirror is live, primary or authorized for writing.
    w={'schema':'bf-grouped-historical-connector-mirror-v1','scope':'PARTIAL_HISTORICAL_ONLY','freshness_verified':False,'write_authorized':False,'manifest':m,'manifest_sha256':manifest_sha,'drive_ids':dict(sorted(mapping.items()))}
    raw=encode(w);require(len(raw)<=CAP,'wrapper bound');return raw
