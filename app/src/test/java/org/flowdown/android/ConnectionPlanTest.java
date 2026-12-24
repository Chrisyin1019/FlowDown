// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ConnectionPlanTest {
    private static final long M=1048576L;

    @Test public void newDefaultsAndLegacyPreferences() throws Exception {
        JSONObject prefs=new JSONObject();
        ConnectionPlan initial=ConnectionPlan.defaults(prefs);
        assertTrue(initial.automatic);
        assertEquals(4,initial.limit);
        prefs.put("split",8);
        assertEquals(4,ConnectionPlan.defaults(prefs).limit);
        assertEquals(8,ConnectionPlan.preference(prefs,false).limit);
        prefs.put("split",2);
        assertEquals(2,ConnectionPlan.defaults(prefs).limit);
        prefs.put("autoSplitMax",6).put("autoSplit",false);
        assertFalse(ConnectionPlan.defaults(prefs).automatic);
        assertEquals(2,ConnectionPlan.defaults(prefs).limit);
        assertEquals(6,ConnectionPlan.preference(prefs,true).limit);
    }

    @Test public void sizesNetworkAndRetriesNeverExceedUserLimit(){
        ConnectionPlan p=new ConnectionPlan(true,16);
        assertEquals(1,p.file(-1));assertEquals(1,p.file(0));assertEquals(1,p.file(4*M));
        assertEquals(2,p.file(4*M+1));assertEquals(2,p.file(16*M));
        assertEquals(3,p.file(24*M));assertEquals(3,p.file(64*M));
        assertEquals(4,p.file(128*M));assertEquals(5,p.file(128*M+1));
        assertEquals(16,p.file(Long.MAX_VALUE));
        assertEquals(1,p.playlist(4));assertEquals(2,p.playlist(5));assertEquals(6,p.playlist(24));
        assertEquals(1,p.network(false,1500,0).file(200*M));
        assertEquals(2,p.network(false,8000,0).file(200*M));
        assertEquals(3,p.network(false,22000,0).playlist(100));
        assertEquals(2,p.network(true,100000,0).playlist(100));
        assertEquals(1,p.network(true,0,1).limit);
        assertEquals(1,p.network(false,0,4).limit);
        assertEquals(16,p.network(false,0,0).limit);
        assertEquals(2,p.unprobed());
        for(int cap=1;cap<=16;cap++){
            ConnectionPlan plan=new ConnectionPlan(true,cap);
            assertTrue(plan.network(true,9000,0).file(Long.MAX_VALUE)<=cap);
            assertTrue(plan.playlist(6000)<=cap);
            assertTrue(plan.unprobed()<=cap);
        }
    }

    @Test public void manualLimitsAreIndependentOfAuto(){
        ConnectionPlan plan=new ConnectionPlan(false,7).network(true,500,2);
        assertEquals(7,plan.file(5*M));assertEquals(7,plan.playlist(30));assertEquals(7,plan.unprobed());
        assertEquals(16,new ConnectionPlan(false,99).limit);
        assertEquals(1,new ConnectionPlan(true,0).limit);
    }

    @Test public void changePausedJobWithoutResettingProgress()throws Exception{
        Item old=new Item();old.state=Item.State.PAUSED;old.url="https://example.org/example";
        old.done=5*M;old.total=24*M;old.tag="tag";old.limit=12;
        JSONObject legacy=old.json();legacy.remove("autoSplit");
        Item job=new Item(legacy,4);
        assertFalse(job.autoSplit);assertEquals(12,job.limit);assertTrue(job.canSetPlan());
        new ConnectionPlan(true,3).apply(job);
        Item resumed=new Item(job.json(),8);
        assertTrue(resumed.autoSplit);assertEquals(3,resumed.limit);
        assertEquals(5*M,resumed.done);assertEquals(24*M,resumed.total);assertEquals("tag",resumed.tag);
        assertEquals(Item.State.PAUSED,resumed.state);
        resumed.stopping=true;assertFalse(resumed.canSetPlan());
        resumed.stopping=false;resumed.cloud=true;assertFalse(resumed.canSetPlan());
        resumed.cloud=false;resumed.state=Item.State.ACTIVE;assertFalse(resumed.canSetPlan());
        resumed.clear();assertTrue(resumed.autoSplit);assertEquals(3,resumed.limit);
    }
}
