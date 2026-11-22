/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
/** Probe loopback ports below the usual client ephemeral range before configuring peers. */
class LocalPorts {
    static List<Integer> allocate(int count){
        List<ServerSocket> sockets=[]
        try{
            int attempts=0
            while(sockets.size()<count){
                if(++attempts>1000)throw new IOException('Could not allocate local notebook ports')
                def socket=new ServerSocket();socket.reuseAddress=false
                try{socket.bind(new InetSocketAddress('127.0.0.1',java.util.concurrent.ThreadLocalRandom.current().nextInt(15000,30000)));sockets.add(socket)}
                catch(java.net.BindException ignored){socket.close()}
            }
            sockets.collect{it.localPort}
        }finally{sockets.each{it.close()}}
    }
    static int one(){allocate(1)[0]}
}
