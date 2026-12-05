import pathlib
p=pathlib.Path('app/src/main/java/com/hmoobgod/bfrevivedsync')
s=(p/'MainActivity.java').read_text(); h=(p/'R50DomUnitHost.java').read_text(); ledger=(p/'R50DomUnitSweep.java').read_text()
checks=[
('compact scan mode', 'domToolBars=new LinearLayout[]{syncBar,bar}' in s and 'dashboardHeader.setVisibility(scanning?android.view.View.GONE:android.view.View.VISIBLE)' in s and 'b.setVisibility(scanning?android.view.View.GONE:android.view.View.VISIBLE)' in s),
('fixed status line', 'status.setSingleLine(true)' in s),
('cancel button', 'domCancelButton.setOnClickListener' in s and 'else cancelDomFlow();});root.addView(domCancelButton)' in s),
('layout restored on every flow end', 'domFlow=false;domLayoutPending=false;setDomScanLayout(false)' in s),
('layout settle before reset', 'domLayoutPending=false;startDomHost(false);},500)' in s),
('dismiss preserves pending start', '!domHost.active()&&!domLayoutPending' in s),
('three consecutive stable reads', 'if(++stableReads<3)' in h),
('bounded recovery from durable anchor', 'recoveries>=4' in h and 'accepted=f;recoveries=0;listener.progress' in h),
('only overlap recovery', '"WINDOW_OVERLAP_MISSING".equals(e.code)&&recoverOverlap' in h),
('distinct storage code', 'CHECKPOINT_WRITE_OR_READBACK_FAILED' in ledger and 'FINAL_CHECKPOINT_READBACK_FAILED' in h),
('no raw exception to UI', 'stop(e.code)' in h and 'stop(e.getMessage())' not in h),
('unchanged final coverage gate', 'boolean done=f.bottom&&staged.size()==f.total' in ledger),
('no publication on partial', '!result.listComplete' in s),
]
for name,ok in checks: assert ok,name
print(f'{len(checks)}/{len(checks)} R51 static mobile Activity wiring checks PASS (not runtime)')
