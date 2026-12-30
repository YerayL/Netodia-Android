// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import static io.github.netodia.BrowseTrail.*;

/** No Android framework, network, media or sign-in required. */
public final class BrowseTrailTest {
    static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError("Navigation case "+checks);checks++;}
    public static void main(String[] args){
        for(int i=HOME;i<=MINE;i++){
            check(root(i)==i);
            check(active(i,ROAM)==i);
            check(active(CLOUD,i)==i);
        }
        check(active(COLLECTION,LOCAL)==LOCAL);
        check(active(COLLECTION,MINE)==MINE);
        check(root(-1)==HOME&&root(57)==HOME);
        BrowseTrail a=new BrowseTrail();
        check(a.pop()==null);
        a.push(new Entry(7,3,"",0,"",10,-17));
        a.push(new Entry(0,1,"",3401001001L,"样例歌单",8,-12));
        a.push(new Entry(0,0,"配乐 & test",0,"",1,-7));
        BrowseTrail b=new BrowseTrail();b.restore(a.save());
        Entry search=b.pop(),detail=b.pop(),list=b.pop();
        check(search.query.equals("配乐 & test")&&search.top==-7);
        check(detail.playlist==3401001001L&&detail.title.equals("样例歌单")&&detail.page==1);
        check(list.mode==7&&list.page==3&&list.index==10&&list.top==-17);
        check(b.pop()==null);
        a.restore("bad state");check(a.pop()==null);
        for(int i=0;i<20;i++)a.push(new Entry(0,i,"",0,"",0,0));
        for(int i=19;i>=8;i--)check(a.pop().page==i);
        check(a.pop()==null);
        a.push(list);a.clear();check(a.pop()==null);
        System.out.println("Navigation: "+checks+" checks passed");
    }
}
