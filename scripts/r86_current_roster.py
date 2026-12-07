#!/usr/bin/env python3
"""Offline, read-only projection from an exact exported observation ledger CSV.
Produces separate current/historical rows, never edits the tracker.
Current means member of latest validated R86 manifest, not necessarily live now."""
import csv
import hashlib
import json
import re
import sys
import managed_views as legacy
SOURCE = "MY_SUMMONER_MEMBERSHIP_V1"
SCOPE = re.compile(r"bulk-[0-9a-f]{64}")
COPY = re.compile(r"[1-9][0-9]{0,31}")
FIELDS = ("unit_id","name","level","type","omni_boost")
def sha(s):
    return hashlib.sha256(s.encode("utf-8")).hexdigest()
def manifest(scope, at, ids):
    if not SCOPE.fullmatch(scope) or not 1 <= len(ids) <= 5000 or len(set(ids)) != len(ids) or not all(COPY.fullmatch(x) for x in ids) or at <= 0:
        raise ValueError("invalid membership")
    ids=sorted(ids)
    digest=sha("bf-membership-v1\n"+scope+"\n"+",".join(ids))
    batch="membership-"+sha(scope+"\n"+str(at)+"\n"+digest)
    def row(rec,field,value,status):
        return [batch,scope,"MEMBERSHIP",str(at),"COMPLETE_MEMBERSHIP",rec,str(at),field,value,str(at),SOURCE,status]
    marker=str(len(ids))+":"+digest
    return [row("manifest","count_sha256",marker,"MEMBERSHIP_BEGIN")]+[row("part-"+str(i//100+1),"owned_copy_ids",",".join(ids[i:i+100]),"MEMBERSHIP_PART") for i in range(0,len(ids),100)]+[row("manifest","count_sha256",marker,"MEMBERSHIP_COMPLETE")]
def project(rows, scope):
    if not SCOPE.fullmatch(scope):raise ValueError("invalid scope")
    pending=[]; last=None; fields={}; record=None
    for row in rows:
        if len(row)!=12 or not row[0]:raise ValueError("invalid observation row")
        if row[1]==scope and row[10]==SOURCE:
            record=None
            if row[11]=="MEMBERSHIP_BEGIN":pending=[row]
            elif row[11]=="MEMBERSHIP_PART":
                if pending:
                    if len(pending)>50:raise ValueError("invalid membership")
                    pending.append(row)
            elif row[11]=="MEMBERSHIP_COMPLETE" and pending:
                pending.append(row)
                ids=[x for p in pending[1:-1] for x in p[8].split(",")]
                at=int(row[3])
                if manifest(scope,at,ids)!=pending:raise ValueError("invalid completed manifest")
                if last and (at<last[0] or at==last[0] and set(ids)!=last[1]):raise ValueError("conflicting membership")
                last=(at,set(ids));pending=[]
            else:raise ValueError("invalid membership row")
            continue
        pending=[]
        if row[1]!=scope or row[10]!="MY_SUMMONER_BULK_PROFILE" or row[4]!="PROVISIONAL_PARTIAL":
            record=None;continue
        if row[11]=="PROVISIONAL_RECORD":record=row;continue
        if row[11]!="PROVISIONAL_FIELD" or record is None or row[:7]!=record[:7]:
            record=None;continue
        if row[2]!="UNITS" or row[7] not in FIELDS:continue
        if not row[5].startswith("bulk-") or not COPY.fullmatch(row[5][5:]) or row[3]!=row[6] or row[3]!=row[9] or int(row[9])<=0:
            raise ValueError("invalid unit field")
        key=(row[5][5:],row[7]);at=int(row[9])
        if key not in fields or at>fields[key][0]:fields[key]=(at,{row[8]})
        elif at==fields[key][0]:fields[key][1].add(row[8])
    if last is None:raise ValueError("no complete membership manifest")
    current=[];historical=[]
    all_ids={i for i,k in fields if k=="unit_id"}
    if not last[1]<=all_ids:raise ValueError("current member missing unit identity")
    for copy in sorted(all_ids):
        out={"copy_id":copy,"membership":"present_at_last_complete_capture" if copy in last[1] else "historical_not_in_last_complete_capture"}
        for name in FIELDS:
            prior=fields.get((copy,name))
            # Later partial observations must not masquerade as fields at the membership timestamp.
            if prior is None or len(prior[1])!=1:out[name]=None
            else:out[name]=next(iter(prior[1]))
        if out["omni_boost"] not in ("0","1","2","3"):out["omni_boost"]=None
        (current if copy in last[1] else historical).append(out)
    return {"membership_observed_at":last[0],"current":current,"historical_not_current":historical,"field_semantics":"latest observed fields; not all from membership timestamp"}
if __name__=="__main__":
    if len(sys.argv)!=3:sys.exit("Usage: r86_current_roster.py ledger.csv bulk-scope")
    with open(sys.argv[1],newline="",encoding="utf-8-sig") as f:
        rows=csv.reader(f)
        if next(rows,None)!=legacy.HEADER:raise ValueError("invalid ledger header")
        print(json.dumps(project(rows,sys.argv[2]),ensure_ascii=False))
