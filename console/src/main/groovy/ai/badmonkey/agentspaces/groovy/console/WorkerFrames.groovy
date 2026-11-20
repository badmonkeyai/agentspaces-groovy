/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


/** Private local process IPC. No listener, Java serialization, or executable deserialization. */
class WorkerFrames {
    static final int MAX_BYTES=16*1024*1024
    static Map read(DataInputStream input){
        int size=input.readInt()
        if(size<1||size>MAX_BYTES)throw new IOException('Invalid console worker frame size')
        byte[] bytes=new byte[size];input.readFully(bytes)
        WorkspaceStore.JSON.readValue(bytes,Map)
    }
    static void write(DataOutputStream output,Map frame){
        byte[] bytes=WorkspaceStore.JSON.writeValueAsBytes(frame)
        if(bytes.length>MAX_BYTES)throw new IOException('Console worker reply exceeds 16 MiB')
        synchronized(output){output.writeInt(bytes.length);output.write(bytes);output.flush()}
    }
}
