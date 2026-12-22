// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.Locale;

/** HTTP metadata is advisory. Never use it for the staging path. */
final class DownloadName {
    private DownloadName(){}

    // RFC 8187 uses percent-encoded octets. A plus sign is a literal plus.
    private static String extended(String raw){
        int first=raw.indexOf('\''), last=raw.indexOf('\'',first+1);
        if(first<1 || last<0)return "";
        Charset charset=switch(raw.substring(0,first).toLowerCase(Locale.ROOT)){
            case "utf-8" -> StandardCharsets.UTF_8;
            case "iso-8859-1" -> StandardCharsets.ISO_8859_1;
            default -> null;
        };
        if(charset==null)return "";
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        for(int k=last+1;k<raw.length();k++){
            char c=raw.charAt(k);
            if(c=='%'){
                if(k+2>=raw.length())return "";
                int a=Character.digit(raw.charAt(++k),16), b=Character.digit(raw.charAt(++k),16);
                if(a<0||b<0)return "";
                bytes.write(a*16+b);
            }else if(c>=32 && c<127)bytes.write(c);
            else return "";
        }
        try{return charset.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString();}
        catch(CharacterCodingException malformed){return "";}
    }

    private static String leaf(String value){
        int slash=Math.max(value.lastIndexOf('/'),value.lastIndexOf('\\'));
        String s=value.substring(slash+1).trim();
        if(s.isEmpty() || s.matches("[. ]+") || s.indexOf('\0')>=0)return "";
        return Links.clean(s);
    }

    static String disposition(String header){
        if(header==null || header.length()>8192)return "";
        String fallback="";
        int pos=header.indexOf(';');
        while(pos>=0 && pos<header.length()){
            int start=++pos;
            while(pos<header.length() && header.charAt(pos)!='=' && header.charAt(pos)!=';')pos++;
            if(pos==header.length())break;
            if(header.charAt(pos)==';')continue;
            String key=header.substring(start,pos).trim();
            pos++;
            while(pos<header.length() && Character.isWhitespace(header.charAt(pos)))pos++;
            String value;
            if(pos<header.length() && header.charAt(pos)=='"'){
                StringBuilder text=new StringBuilder();
                pos++;
                while(pos<header.length() && header.charAt(pos)!='"'){
                    char c=header.charAt(pos++);
                    if(c=='\\' && pos<header.length() && (header.charAt(pos)=='"' || header.charAt(pos)=='\\'))
                        c=header.charAt(pos++);
                    text.append(c);
                }
                if(pos==header.length())break;
                value=text.toString();
                pos=header.indexOf(';',pos+1);
            }else{
                int end=header.indexOf(';',pos);
                value=header.substring(pos,end<0?header.length():end).trim();
                pos=end;
            }
            if(key.equalsIgnoreCase("filename*")){
                String decoded=leaf(extended(value));
                if(!decoded.isEmpty())return decoded;
            }else if(key.equalsIgnoreCase("filename") && fallback.isEmpty()){
                fallback=leaf(value);
            }
        }
        return fallback;
    }

    static String suggest(String original,String destination,String header,String type){
        String name=disposition(header);
        if(name.isEmpty()){
            String initial=Links.name(original), redirected=Links.name(destination);
            name=redirected.contains(".")||(!initial.contains(".")&&!redirected.equals("download"))?
                redirected:initial;
        }
        if(name.contains(".") || type==null)return name;
        String mime=type.split(";",2)[0].trim().toLowerCase(Locale.ROOT);
        String ext=switch(mime){
            case "application/octet-stream","" -> null;
            case "application/zip","application/x-zip-compressed" -> "zip";
            case "application/vnd.android.package-archive" -> "apk";
            case "application/x-bittorrent" -> "torrent";
            case "application/metalink4+xml" -> "meta4";
            case "application/metalink+xml" -> "metalink";
            default -> android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
        };
        return ext==null || !ext.matches("[A-Za-z0-9]{1,16}")?name:Links.clean(name+"."+ext);
    }
}
