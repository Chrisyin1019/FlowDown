// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.util.function.Consumer;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.flowdown.android.Item.State.*;

public class RowTest {
    private static void changed(Item original,Consumer<Item> edit){
        Item next=original.copy();
        edit.accept(next);
        assertFalse(original.sameRow(next));
        assertFalse(next.sameRow(original));
    }

    @Test public void refreshOnlyWhenRowChanges(){
        Item item=new Item();item.state=PAUSED;
        assertFalse(item.sameRow(null));
        assertTrue(item.sameRow(item.copy()));
        Item next=item.copy();
        next.map=3;next.limit=2;next.autoSplit=true;next.looseResume=true;
        assertTrue(item.sameRow(next));
        changed(item,i->i.id=Item.key());
        changed(item,i->i.name="example.mp4");
        changed(item,i->i.state=ACTIVE);
        changed(item,i->i.stopping=true);
        changed(item,i->i.proxy=true);
        item.state=ERROR;
        changed(item,i->i.reason="等待重試");
    }

    @Test public void progressAndVideoSegmentsRefresh(){
        Item item=new Item();item.state=ACTIVE;
        changed(item,i->i.done=5);
        changed(item,i->i.total=10);
        changed(item,i->i.speed=8);
        changed(item,i->i.count=2);
        changed(item,i->i.hls=true);
        item.hls=true;item.segments=8;
        changed(item,i->i.segments=9);
        changed(item,i->i.segment=1);
    }

    @Test public void completedRowsReflectDeletionAndPlayback(){
        Item item=new Item();item.state=DONE;
        assertTrue(item.sameRow(item.copy()));
        changed(item,i->i.busy=true);
        changed(item,i->i.video=true);
        item.video=true;
        changed(item,i->i.mode=2);
    }
}
