// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.io.IOException;
import java.io.InputStream;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Properties;

/** Times come from the native build, never from the phone's clock. */
record BuildMoment(String compiler, ZonedDateTime start, ZonedDateTime finish) {
    private static final ZoneId TAIPEI=ZoneId.of("Asia/Taipei");
    private static final DateTimeFormatter DISPLAY=DateTimeFormatter.ofPattern("MM/dd  HH:mm:ss",Locale.ROOT);
    static BuildMoment read(InputStream in) throws IOException {
        Properties p=new Properties();
        p.load(in);
        String rust=p.getProperty("rustc","");
        if(!rust.matches("[0-9]+\\.[0-9]+\\.[0-9]+"))return null;
        try {
            long first=Long.parseLong(p.getProperty("x86_64.start"));
            long end=Long.parseLong(p.getProperty("x86_64.finish"));
            long next=Long.parseLong(p.getProperty("arm64-v8a.start"));
            long last=Long.parseLong(p.getProperty("arm64-v8a.finish"));
            if(first>end || end>next || next>last)return null;
            for(String abi:new String[]{"x86_64","arm64-v8a"})
                if(!p.getProperty(abi+".sha256","").matches("[0-9a-f]{64}"))return null;
            ZonedDateTime a=Instant.ofEpochSecond(first).atZone(TAIPEI);
            ZonedDateTime b=Instant.ofEpochSecond(last).atZone(TAIPEI);
            if(!a.toLocalDate().equals(LocalDate.of(2026,12,31)) ||
               !b.toLocalDate().equals(LocalDate.of(2027,1,1)))return null;
            return new BuildMoment(rust,a,b);
        } catch(NumberFormatException | DateTimeException invalid){return null;}
    }
    String title(){return "RUST編譯真的慢，"+start.getYear()+"編譯到"+finish.getYear();}
    String times(){return DISPLAY.format(start)+"  →  "+DISPLAY.format(finish);}
}
