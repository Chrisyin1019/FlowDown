// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.net.SocketException;
import java.net.SocketTimeoutException;
import org.junit.Assume;
import org.junit.Test;
import static org.flowdown.android.Item.State.*;
import static org.junit.Assert.*;

public class RemoteQueueTest {
    private static Item remote(){
        Item i=new Item();
        i.cloud=true;i.submitted=true;i.state=REMOTE;
        i.done=800;i.total=1000;i.speed=75;i.count=2;
        return i;
    }

    @Test public void pauseAllIncludesOnlyUnsentQueueEntries(){
        Item i=remote();
        assertFalse(Remote.canPauseLocally(i));
        i.state=WAITING;
        assertFalse(Remote.canPauseLocally(i));
        i.submitted=false;
        assertTrue(Remote.canPauseLocally(i));
        i.state=QUEUED;
        assertTrue(Remote.canPauseLocally(i));
        i.busy=true;
        assertFalse(Remote.canPauseLocally(i));
        i.busy=false;i.state=PAUSED;
        assertFalse(Remote.canPauseLocally(i));
    }

    @Test public void offlinePollResumesAsStatusOnlyAcrossRestart() throws Exception {
        Item i=remote();i.next=20000;
        Remote.syncFailed(i,"",new SocketException(),false,300);
        assertEquals(REMOTE,i.state);assertEquals(0,i.next);
        assertEquals(0,i.speed);assertEquals(0,i.count);
        Item restored=new Item(i.json());
        assertTrue(restored.submitted);assertEquals(REMOTE,restored.state);
        assertEquals(i.remoteId,restored.remoteId);assertEquals(800,restored.done);
        assertFalse(restored.work());
        i.submitted=false;
        Remote.syncFailed(i,"",new SocketException(),false,300);
        assertEquals(WAITING,i.state);assertTrue(Remote.canPauseLocally(i));
    }

    @Test public void handoverRetriesAreBounded(){
        Item i=remote();
        for(long delay:new long[]{3500,7000,14000}){
            Remote.syncFailed(i,"",new SocketTimeoutException(),true,500);
            assertEquals(REMOTE,i.state);assertEquals(500+delay,i.next);
        }
        Remote.syncFailed(i,"",new SocketTimeoutException(),true,500);
        assertEquals(ERROR,i.state);assertTrue(i.submitted);
    }

    @Test public void noReplayOfCommandsOrPermanentErrors(){
        for(String command:new String[]{"pause","unpause"}){
            Item i=remote();
            if(command.equals("unpause"))i.state=PAUSED;
            Remote.syncFailed(i,command,new SocketException(),false,0);
            assertEquals(ERROR,i.state);assertTrue(i.submitted);
        }
        for(Exception error:new Exception[]{new Links.Status(403),new Remote.Rejected("not found"),
                new javax.net.ssl.SSLException("certificate")}){
            Item i=remote();
            Remote.syncFailed(i,"",error,false,0);
            assertEquals(ERROR,i.state);assertTrue(i.submitted);
        }
    }

    @Test public void acknowledgedGidIsNeverResubmitted() throws Exception {
        String rpc=System.getenv("FLOW_RPC"),secret=System.getenv("FLOW_SECRET");
        Assume.assumeNotNull(rpc,secret);
        Item i=remote();
        // A fresh GID does not exist in the local fixture. A second add would fail URL validation.
        try{new Remote(rpc,secret).sync(i,"");fail("unexpected remote job");}
        catch(Remote.Rejected e){assertTrue(e.missing);}
    }
}
