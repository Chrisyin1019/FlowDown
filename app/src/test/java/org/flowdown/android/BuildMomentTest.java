// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.Test;
import static org.junit.Assert.*;

public class BuildMomentTest {
    private static final long MIDNIGHT=Instant.parse("2026-12-31T16:00:00Z").getEpochSecond();
    private static BuildMoment sample(long a,long b,long c,long d)throws Exception{
        String hash="a".repeat(64);
        String data="rustc=1.93.1\nx86_64.start="+a+"\nx86_64.finish="+b+
            "\narm64-v8a.start="+c+"\narm64-v8a.finish="+d+
            "\nx86_64.sha256="+hash+"\narm64-v8a.sha256="+hash;
        return BuildMoment.read(new ByteArrayInputStream(data.getBytes(StandardCharsets.US_ASCII)));
    }
    @Test public void taipeiTimeIndependentOfDeviceClock()throws Exception{
        BuildMoment m=sample(MIDNIGHT-30,MIDNIGHT-16,MIDNIGHT-14,MIDNIGHT+1);
        assertEquals("RUST編譯真的慢，2026編譯到2027",m.title());
        assertEquals("12/31  23:59:30  →  01/01  00:00:01",m.times());
    }
    @Test public void noBannerForOtherBuilds()throws Exception{
        assertNull(sample(MIDNIGHT-30,MIDNIGHT-16,MIDNIGHT-14,MIDNIGHT-1));
        assertNull(sample(MIDNIGHT,MIDNIGHT+10,MIDNIGHT+14,MIDNIGHT+29));
        assertNull(sample(MIDNIGHT-1,MIDNIGHT-10,MIDNIGHT-2,MIDNIGHT+1));
        assertNull(sample(MIDNIGHT-30,MIDNIGHT-4,MIDNIGHT-10,MIDNIGHT+1));
        assertNull(BuildMoment.read(new ByteArrayInputStream(new byte[0])));
    }
}
