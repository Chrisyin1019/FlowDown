// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.util.Arrays;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class RemoveTest {
    private static final String FIRST="content://media/external_primary/downloads/15";
    @Test public void legacyOnlyWhenSingleFileIsCertain()throws Exception{
        Item i=new Item();i.uri=FIRST;i.state=Item.State.DONE;
        JSONObject legacy=i.json();legacy.remove("outputs");
        assertTrue(new Item(legacy).canDeleteFiles());
        for(int mode=1;mode<=3;mode++)assertFalse(new Item(legacy.put("mode",mode)).canDeleteFiles());
    }
    @Test public void multiFileSurvivesRestartAndIsScoped()throws Exception{
        Item i=new Item();i.uri=FIRST;i.state=Item.State.DONE;i.mode=2;
        i.outputs=Arrays.asList(FIRST,"content://media/external/downloads/16");
        Item j=new Item(i.json());
        assertEquals(i.outputs,j.outputs);assertTrue(j.canDeleteFiles());
        j.busy=true;assertFalse(j.canDeleteFiles());
        j.busy=false;j.cloud=true;assertFalse(j.canDeleteFiles());
        j.cloud=false;j.state=Item.State.PAUSED;assertFalse(j.canDeleteFiles());
    }
    @Test public void neverDeleteCollectionsOrUnrelatedUris(){
        Item i=new Item();i.uri=FIRST;i.state=Item.State.DONE;
        for(String path:new String[]{"","content://media/external/downloads","file:///data/test",
            "content://other/external/downloads/15",FIRST+"?all=1",FIRST+"/../12"}){
            i.outputs=Arrays.asList(FIRST,path);assertFalse(i.canDeleteFiles());
        }
    }
}
