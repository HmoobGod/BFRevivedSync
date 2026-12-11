package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;

/** Conservative, read-only physical allocation budget. INSERT_ROWS can allocate
 * whole rows even where the visible ledger has blank capacity. Never count blank
 * cells or archived-but-present tabs as free space. No pruning or reclamation. */
final class R160WorkbookBudget {
    static final class Grid {
        final int id,rows,cols; final String title;
        Grid(int id,String title,int rows,int cols){this.id=id;this.title=title;this.rows=rows;this.cols=cols;}
    }
    final long allocated; final int ledgerRows,ledgerCols,rosterRows;
    private R160WorkbookBudget(long allocated,int ledgerRows,int ledgerCols,int rosterRows){
        this.allocated=allocated;this.ledgerRows=ledgerRows;this.ledgerCols=ledgerCols;this.rosterRows=rosterRows;
    }
    static R160WorkbookBudget inspect(List<Grid> grids)throws IOException{
        Set<Integer> ids=new HashSet<>();Set<String> titles=new HashSet<>();
        long cells=0;int lr=-1,lc=-1,rr=-1;
        for(Grid g:grids){
            if(g==null||g.id<0||g.title==null||g.title.isEmpty()||!ids.add(g.id)||!titles.add(g.title))throw new IOException("Invalid workbook capacity metadata");
            cells=AiWorkbookCapacity.addGrid(cells,g.rows,g.cols);
            if(SheetsSnapshot.TAB.equals(g.title)){
                if(g.cols<SheetsSnapshot.HEADER.size()||g.rows>PagedSheetRead.MAX_ROWS)throw new IOException("Invalid managed grid row count");
                lr=g.rows;lc=g.cols;
            }
            boolean rosterId=g.id==R88Projection.ID,rosterTitle=R88Projection.TAB.equals(g.title);
            if(rosterId||rosterTitle){
                if(!rosterId||!rosterTitle||g.cols!=R88Projection.WIDTH||g.rows<3||g.rows>R88Projection.MAX_ROWS)throw new IOException("projection ownership");
                rr=g.rows;
            }
        }
        if(lr<1)throw new IOException("Invalid workbook capacity metadata");
        AiWorkbookCapacity.require(cells,0);
        return new R160WorkbookBudget(cells,lr,lc,rr);
    }
    long reserve(int observedLast,long inserted,int requiredRoster)throws IOException{
        if(observedLast<1||observedLast>ledgerRows||inserted<0||inserted>PagedSheetRead.MAX_ROWS-observedLast||requiredRoster<0||requiredRoster>R88Projection.MAX_ROWS||(requiredRoster>0&&requiredRoster<3))throw new IOException("Invalid managed capacity plan");
        // All planned appends, including membership rows, can allocate entire
        // grid rows. Using the visible row count instead would underestimate.
        long raw=inserted*ledgerCols;
        long roster=requiredRoster==0?0:(long)Math.max(0,requiredRoster-Math.max(0,rosterRows))*R88Projection.WIDTH;
        long added=raw+roster;
        AiWorkbookCapacity.require(allocated,added);
        return added;
    }
}
