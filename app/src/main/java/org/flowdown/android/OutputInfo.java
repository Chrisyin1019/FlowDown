// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.json.JSONObject;

/** Expected MediaStore metadata, never a filesystem path to delete. */
final class OutputInfo {
    static final String ROOT="Download/FlowDown/";
    final String folder,name;
    final long bytes;
    OutputInfo(String folder,String name,long bytes){
        this.folder=folder;this.name=name;this.bytes=bytes;
    }
    OutputInfo(JSONObject row){
        this(row.optString("folder"),row.optString("name"),row.optLong("bytes",-1));
    }
    JSONObject json()throws Exception{
        return new JSONObject().put("folder",folder).put("name",name).put("bytes",bytes);
    }
    boolean matches(String expectedOwner,String owner,String path,String display,long size){
        return expectedOwner.equals(owner) && folder.startsWith(ROOT) && folder.equals(path)
            && !name.isEmpty() && name.equals(display) && bytes>=0 && bytes==size;
    }
}
