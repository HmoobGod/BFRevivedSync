"""Offline BF capture exporter. Run with one capture path and an empty output directory."""
import csv, io, datetime, hashlib, json, pathlib, sys

def require(ok):
    if not ok:
        raise ValueError("Unexpected or incomplete capture; no export")

def restore(d):
    header,first=d["prefix"]
    rows=[header,first]
    t=first[3]
    for cat,group in d["records"].items():
        for key,fields in group.items():
            common=first[:2]+[cat,t,first[4],key,t]
            rows.append(common+["","","",first[10],"PROVISIONAL_RECORD"])
            for k,v in fields.items():
                rows.append(common+[k,v,t,first[10],"PROVISIONAL_FIELD"])
    return {"Captured observations":rows,"Metadata":d["Metadata"]}

def convert(raw):
    doc=json.loads(raw)
    rows=doc["Captured observations"]
    require(rows[1][7]=="bulk_count_evidence")
    records={}
    for row in rows[2:]:
        cat,key=row[2],row[5]
        group=records.setdefault(cat,{})
        if row[11]=="PROVISIONAL_RECORD":
            require(key not in group)
            group[key]={}
        else:
            require(row[11]=="PROVISIONAL_FIELD" and row[7] not in group[key])
            group[key][row[7]]=row[8]
    units=records["UNITS"]
    account=records["ACCOUNT"]["bulk-current"]
    require(len(units)==int(account["unit_box_used"])==int(rows[1][8]))
    squads=[]
    for key,s in sorted(records["SQUADS"].items(),key=lambda item:tuple(map(int,item[0].split("-")[1:]))):
        members=[]
        for field,copy in s.items():
            if not field.endswith("_copy_id"):continue
            slot=int(field.split("_")[1])
            u=units["bulk-"+copy]
            name=u.get("name") or {"990006":"Revived Hero Joppe"}.get(u["unit_id"])
            member=dict(slot=slot,copy_id=copy,name=name,name_source="capture" if u.get("name") else "catalog" if name else "unknown")
            flag=s.get("slot_%d_leader"%slot)
            if flag in ("true","false"):member["leader"]=flag=="true"
            for k in ("unit_id","type","level","omni_boost","sp_spent","sp_available","sp_skill_ids","elgif_id"):
                if k in u:member[k]=u[k]
            if "sphere_by_slot" in u:
                equipment=[]
                for sid in u["sphere_by_slot"].split(","):
                    if sid=="empty":equipment.append("empty");continue
                    item=records["SPHERES"].get("bulk-"+sid) or records["ITEMS"].get("bulk-"+sid,{})
                    gear=dict(id=sid,name=item.get("name"))
                    if not gear["name"] and sid=="99000010":
                        gear.update(name="iJoppe 30 Pro Max",name_source="catalog")
                    equipment.append(gear)
                member["sphere_slots"]=equipment
            members.append(member)
        squads.append(dict(deck=s["deck_type"],number=s["number"],kind=s.get("kind"),cost=s.get("cost"),cap=s.get("cap"),
                           members=sorted(members,key=lambda m:m["slot"]) or None))
    summary=dict(captured_utc=datetime.datetime.fromtimestamp(int(rows[1][3])/1000,datetime.timezone.utc).isoformat(),
                 source_sha256=hashlib.sha256(raw).hexdigest(),active_squad=account.get("active_squad"),
                 note="Absent fields and null members are unknown. Copy IDs distinguish duplicates. Only explicit empty slots are empty.",
                 squads=squads)
    full=dict(summary,records=records,Metadata=doc["Metadata"],prefix=rows[:2])
    pack=lambda x:json.dumps(x,ensure_ascii=False,separators=(",",":")).encode()
    compact=pack(full)
    require(restore(json.loads(compact))==doc and len(compact)<25000000)
    table=io.StringIO()
    writer=csv.writer(table)
    writer.writerow(["deck","squad","kind","slot","leader","copy_id","unit","name_source","type","level","SP spent","spheres in order"])
    for squad in squads:
        for unit in squad["members"] or [{}]:
            names=[g if g=="empty" else g["name"] or "#"+g["id"] for g in unit.get("sphere_slots",[])]
            values=[squad["deck"],squad["number"],squad["kind"]]+[unit.get(k) for k in
                ("slot","leader","copy_id","name","name_source","type","level","sp_spent")]+[" | ".join(names) or None]
            def safe(value):
                text="unknown" if value is None else str(value)
                return "'"+text if text.lstrip().startswith(("=","+","-","@")) else text
            writer.writerow([safe(v) for v in values])
    return {"BF-Squads.json":pack(summary),"BF-Account-Compact.json":compact,"BF-Squads.csv":table.getvalue().encode()}

if __name__=="__main__":
    data=convert(pathlib.Path(sys.argv[1]).read_bytes())
    out=pathlib.Path(sys.argv[2])
    out.mkdir(mode=0o700,parents=True,exist_ok=True)
    require(not any((out/k).exists() for k in data))
    for name,body in data.items():
        with (out/name).open("xb") as f:f.write(body)
        print(name,len(body),hashlib.sha256(body).hexdigest())
