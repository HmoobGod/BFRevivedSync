package com.hmoobgod.bfrevivedsync;

import java.io.IOException;

final class R218CapacityTest {
    static int n;
    static void yes(boolean v){if(!v)throw new AssertionError("assertion "+n);n++;}
    interface Work{void run()throws IOException;}
    static void invalid(Work w)throws IOException{try{w.run();throw new AssertionError("accepted invalid metadata");}catch(AiWorkbookCapacity.Exceeded wrong){throw wrong;}catch(IOException expected){n++;}}
    static AiWorkbookCapacity.Exceeded blocked(long a,long b,long c,int g)throws IOException{
        try{AiWorkbookCapacity.requireWithInactive(a,b,c,g);throw new AssertionError("capacity bypass");}catch(AiWorkbookCapacity.Exceeded e){n++;return e;}
    }
    public static void main(String[] args)throws IOException{
        AiWorkbookCapacity.requireWithInactive(9_000_000,1_000_000,4_000_000,20);n++;
        AiWorkbookCapacity.requireWithInactive(9_000_000,0,0,0);n++;
        AiWorkbookCapacity.Exceeded e=blocked(9_000_000,2_000_000,4_000_000,20);
        yes(e.allocated==9_000_000&&e.additional==2_000_000);
        yes(e.getMessage().contains("Minimum capacity relief: 1000000 cells"));
        yes(e.getMessage().contains("Inactive stage grids: 20 (4000000 cells; review candidates only)"));
        yes(e.getMessage().contains("3000000 cells free after publication"));
        yes(e.getMessage().contains("No retirement authorized"));
        yes(blocked(9_000_000,2_000_000,500_000,1).getMessage().contains("500000 cells still needed"));
        yes(blocked(9_000_000,2_000_000,1_000_000,1).getMessage().contains("0 cells free after publication"));
        yes(blocked(10_000_000,1,0,0).getMessage().contains("1 cells still needed"));
        yes(blocked(Long.MAX_VALUE,Long.MAX_VALUE,0,0).getMessage().contains("18446744073699551614 cells"));
        invalid(()->AiWorkbookCapacity.requireWithInactive(1,1,2,1));
        invalid(()->AiWorkbookCapacity.requireWithInactive(1,1,0,1));
        invalid(()->AiWorkbookCapacity.requireWithInactive(1,1,1,0));
        invalid(()->AiWorkbookCapacity.requireWithInactive(1,1,-1,0));
        invalid(()->AiWorkbookCapacity.requireWithInactive(1,1,1,2));
        invalid(()->AiWorkbookCapacity.requireWithInactive(1,1,0,-1));
        invalid(()->AiWorkbookCapacity.requireWithInactive(1,-1,0,0));
        yes(AiWorkbookCapacity.addGrid(1,100,20)==2001);
        invalid(()->AiWorkbookCapacity.addGrid(Long.MAX_VALUE,1,1));
        try{AiWorkbookCapacity.require(10_000_000,1);throw new AssertionError("capacity bypass");}catch(AiWorkbookCapacity.Exceeded old){yes(!old.getMessage().contains("Inactive stage grids"));}
        System.out.println("R218 capacity diagnostics: "+n+" assertions PASS");
    }
}
