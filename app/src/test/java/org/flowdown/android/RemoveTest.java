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
        assertFalse(new Item(i.json()).canDeleteFiles());
        i.outputInfo=new java.util.HashMap<>();
        for(String path:i.outputs)i.outputInfo.put(path,new OutputInfo(OutputInfo.ROOT+"set/","part"+path.substring(path.length()-2),100));
        Item j=new Item(i.json());
        assertTrue(j.expected(FIRST).matches("app","app","Download/FlowDown/set/","part15",100));
        assertEquals(i.outputs,j.outputs);assertTrue(j.canDeleteFiles());
        j.busy=true;assertFalse(j.canDeleteFiles());
        j.busy=false;j.cloud=true;assertFalse(j.canDeleteFiles());
        j.cloud=false;j.state=Item.State.PAUSED;assertFalse(j.canDeleteFiles());
    }
    @Test public void neverDeleteCollectionsOrUnrelatedUris(){
        Item i=new Item();i.uri=FIRST;i.state=Item.State.DONE;
        for(String path:new String[]{"","content://media/external/downloads","file:///data/test",
            "content://other/external/downloads/15",FIRST+"?all=1",FIRST+"/../12"}){
            i.uri=path;i.outputs=java.util.Collections.singletonList(path);assertFalse(i.canDeleteFiles());
        }
    }
    @Test public void staleDialogCannotRemoveCompletedTaskOrCancelDuringExport(){
        Item i=new Item();i.state=Item.State.ACTIVE;
        assertTrue(i.canRemove(true));assertFalse(i.canRemove(false));
        i.state=Item.State.SAVING;assertFalse(i.canRemove(true));
        i.state=Item.State.DONE;assertFalse(i.canRemove(true));assertTrue(i.canRemove(false));
        i.busy=true;assertFalse(i.canRemove(false));assertFalse(i.work());
    }
    @Test public void movedRenamedResizedOrForeignFileIsRetained(){
        Item i=new Item();i.uri=FIRST;i.name="original.mp4";i.done=42;
        OutputInfo f=i.expected(FIRST);
        assertTrue(f.matches("app","app",OutputInfo.ROOT,i.name,42));
        assertFalse(f.matches("app","app",OutputInfo.ROOT+"new/",i.name,42));
        assertFalse(f.matches("app","app",OutputInfo.ROOT,"edited.mp4",42));
        assertFalse(f.matches("app","app",OutputInfo.ROOT,i.name,43));
        assertFalse(f.matches("app","another",OutputInfo.ROOT,i.name,42));
    }
}
