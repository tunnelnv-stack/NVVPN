package net.finlandvpn.client;

/** Never confuse a TUN descriptor with a working peer. Pure, independently tested logic. */
final class TunnelHealth {
    enum State { DISCONNECTED, CONNECTING, CONNECTED, DISCONNECTING, ERROR }
    static final class Counters {
        long rx,tx,handshake;
        static Counters parse(String runtime) {
            if(runtime==null||runtime.length()>262144)throw new IllegalArgumentException();
            Counters c=new Counters();
            for(String line:runtime.split("\n")) {
                if(line.startsWith("rx_bytes="))c.rx=positive(line.substring(9));
                else if(line.startsWith("tx_bytes="))c.tx=positive(line.substring(9));
                else if(line.startsWith("last_handshake_time_sec="))c.handshake=positive(line.substring(24));
            }return c;
        }
        private static long positive(String s){long n=Long.parseLong(s);if(n<0)throw new IllegalArgumentException();return n;}
    }
    static State evaluate(Counters c,long now,long elapsed,boolean network) {
        return evaluate(c,now,elapsed,network,true);
    }
    /** A remembered handshake must not confirm a newly selected physical path. */
    static final class PathProof {
        private boolean pending;
        private long rx,tx;
        void changed(Counters c){pending=true;rx=c.rx;tx=c.tx;}
        boolean observe(Counters c){
            if(pending&&c.rx>rx&&c.tx>tx)pending=false;
            return !pending;
        }
    }
    static State evaluate(Counters c,long now,long elapsed,boolean network,boolean pathConfirmed) {
        if(!network)return State.CONNECTING;
        long age=now-c.handshake;
        if(pathConfirmed&&c.handshake>0&&age>=0&&age<180&&c.rx>0&&c.tx>0)return State.CONNECTED;
        return elapsed>=45000?State.ERROR:State.CONNECTING;
    }
}
