package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;

public final class R160WorkbookBudgetTest {
    static int checks;
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);checks++;}
    interface Work{void run()throws IOException;}
    static void reject(Work work)throws IOException{try{work.run();throw new AssertionError("must reject");}catch(IOException expected){checks++;}}
    static R160WorkbookBudget.Grid grid(int id,String title,int rows,int cols){return new R160WorkbookBudget.Grid(id,title,rows,cols);}
    static R160WorkbookBudget book(long total,int ledgerRows,int ledgerCols,int rosterRows)throws IOException{
        List<R160WorkbookBudget.Grid> g=new ArrayList<>();
        g.add(grid(1,SheetsSnapshot.TAB,ledgerRows,ledgerCols));
        if(rosterRows>0)g.add(grid(R88Projection.ID,R88Projection.TAB,rosterRows,R88Projection.WIDTH));
        long filler=total-(long)ledgerRows*ledgerCols-(long)Math.max(0,rosterRows)*R88Projection.WIDTH;
        g.add(grid(20007,"Old hidden generation",(int)filler,1));
        return R160WorkbookBudget.inspect(g);
    }
    static final class Guarded extends R86MembershipTest.Fake{
        boolean reject;int checks,plannedRows,roster;
        public void preflightIndexedCapacity(R80BulkIndex i,List<List<List<String>>> plan,R86Membership m)throws IOException{
            checks++;plannedRows=plan.stream().mapToInt(List::size).sum();roster=i.plannedRosterRows(plan,m);
            if(reject)book(9_999_999,2000,12,0).reserve(i.lastRow(),plannedRows,roster);
        }
    }
    public static void main(String[] args)throws Exception{
        R160WorkbookBudget current=book(9388334,163500,12,6182);
        check(current.allocated==9388334,"count every physical tab");
        check(current.reserve(162534,4617,6182)==55404,"worst-case row insertion even with blanks");
        check(current.reserve(162534,3,6183)==45,"includes roster growth");
        check(book(9388334,163500,16,6182).reserve(162534,3,6182)==48,"entire physical ledger width");
        check(book(9388334,163500,12,0).reserve(162534,3,6182)==55674,"new roster grid");
        check(current.reserve(162534,0,6182)==0,"unchanged allocation");
        check(book(9999988,2000,12,3).reserve(1,1,3)==12,"exact limit permitted");
        try{book(9999989,2000,12,3).reserve(1,1,3);throw new AssertionError("capacity refusal");}
        catch(AiWorkbookCapacity.Exceeded e){check(e.allocated==9999989&&e.additional==12,"typed refusal");}
        reject(()->current.reserve(163501,1,6182));reject(()->current.reserve(162534,-1,6182));reject(()->current.reserve(162534,1,10003));
        reject(()->R160WorkbookBudget.inspect(Arrays.asList(grid(1,SheetsSnapshot.TAB,100,12),grid(1,"duplicate",100,1))));
        reject(()->R160WorkbookBudget.inspect(Arrays.asList(grid(1,SheetsSnapshot.TAB,100,12),grid(2,SheetsSnapshot.TAB,100,12))));
        reject(()->R160WorkbookBudget.inspect(Arrays.asList(grid(1,SheetsSnapshot.TAB,100,12),grid(2,R88Projection.TAB,100,9))));
        reject(()->R160WorkbookBudget.inspect(Collections.singletonList(grid(1,"missing ledger",100,12))));
        Guarded f=new Guarded();SheetsWriter w=new SheetsWriter(f);f.reject=true;
        reject(()->w.publishBulk(R86MembershipTest.snapshot(100,1,3)));
        check(f.posts==0&&f.rows.size()==1&&f.checks==1&&f.roster==5&&f.plannedRows>3,"whole plan refused before first append");
        f.reject=false;check(w.publishBulk(R86MembershipTest.snapshot(101,1,3))==SheetsWriter.Outcome.WRITTEN,"admitted plan");
        check(f.roster==5,"initial roster rows");int posts=f.posts;
        check(w.publishBulk(R86MembershipTest.snapshot(102,1,3))==SheetsWriter.Outcome.ALREADY_PRESENT&&f.posts==posts&&f.checks==2,"unchanged bypasses append preflight");
        check(w.publishBulk(R86MembershipTest.snapshot(103,2,4))==SheetsWriter.Outcome.WRITTEN&&f.roster==6,"historical and acquired copies included");
        R80BulkIndex archive=new R80BulkIndex(R80BulkIndexTest.scope());
        for(int i=1;i<30;i++)archive.observe(Arrays.asList(Integer.toString(i),"fictional","UNITS","100","complete",Integer.toString(i),"100","name","Unit \ud83e\udd8b\n=1","100","fixture","PROVISIONAL_FIELD"));
        check(archive.lastRow()==30&&archive.historyDigestHex().equals("4db573bdbf32e643d43802ac69ca814f45eaa138b7d69520bc511756da664525"),"Python archive and native ordered history digest parity");
        System.out.println(checks+" R160 workbook capacity assertions passed; 4617 rows reserve 55404 cells; 3 rows plus one roster row reserve 45 cells.");
    }
}
