package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
final class R90ProjectionDelta {
    static final class Span{
        final int first,left,right;int end;
        Span(int first,int left,int right){this.first=first;end=first+1;this.left=left;this.right=right;}
    }
    static List<Span> spans(List<List<String>> prior,List<List<String>> next)throws IOException{
        if(prior.size()>R88Projection.MAX_ROWS||next.size()>R88Projection.MAX_ROWS)throw new IOException("projection capacity");
        List<Span> out=new ArrayList<>();
        for(int i=0;i<Math.max(prior.size(),next.size());i++){
            List<String> a=i<prior.size()?prior.get(i):R88Projection.blank(),b=i<next.size()?next.get(i):R88Projection.blank();
            if(a.size()!=R88Projection.WIDTH||b.size()!=R88Projection.WIDTH)throw new IOException("projection shape");
            int left=R88Projection.WIDTH,right=0;
            for(int j=0;j<R88Projection.WIDTH;j++)if(!a.get(j).equals(b.get(j))){left=Math.min(left,j);right=j+1;}
            if(right==0)continue;
            Span p=out.isEmpty()?null:out.get(out.size()-1);
            if(p!=null&&p.end==i&&p.left==left&&p.right==right)p.end++;else out.add(new Span(i,left,right));
        }
        return out;
    }
    static int cells(List<Span> spans){int n=0;for(Span s:spans)n+=(s.end-s.first)*(s.right-s.left);return n;}
}
