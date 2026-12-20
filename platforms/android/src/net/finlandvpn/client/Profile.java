package net.finlandvpn.client;

import java.util.*;

/** Strict, offline AWG 3.1 parser. Errors never include configuration values. */
public final class Profile {
    public final String address, endpoint, config;
    public final List<String> dns;
    public final int mtu;
    private final Map<String,String> iface, peer;
    private static final Set<String> INTERFACE = fields("privatekey address dns mtu listenport jc jmin jmax s1 s2 s3 s4 h1 h2 h3 h4 i1 i2 i3 i4 i5 headerprotectionkey contentpaddingaddition rekeyaftertime rekeytimeout rejectaftertime keepalivetimeout maxhandshakeattempts randomtrailers disablecookies");
    private static final Set<String> PEER = fields("publickey presharedkey endpoint allowedips persistentkeepalive");
    private static final Map<String,String> NAMES = new HashMap<>();
    static {
        String[] pairs = {"privatekey:private_key", "publickey:public_key", "presharedkey:preshared_key", "listenport:listen_port", "headerprotectionkey:header_protection_key", "contentpaddingaddition:content_padding_addition", "rekeyaftertime:rekey_after_time", "rekeytimeout:rekey_timeout", "rejectaftertime:reject_after_time", "keepalivetimeout:keepalive_timeout", "maxhandshakeattempts:max_handshake_attempts", "randomtrailers:random_trailers", "disablecookies:disable_cookies", "persistentkeepalive:persistent_keepalive_interval"};
        for (String pair : pairs) { String[] p=pair.split(":"); NAMES.put(p[0],p[1]); }
    }
    public static final class Invalid extends Exception {
        public Invalid(String message) { super(message); }
    }
    private Profile(String input, Map<String,String> i, Map<String,String> p) throws Invalid {
        config=input; iface=i; peer=p;
        address=i.get("address").split("/")[0]; endpoint=p.get("endpoint");
        dns=Collections.unmodifiableList(Arrays.asList(i.get("dns").split("\\s*,\\s*")));
        mtu=(int)number(i.getOrDefault("mtu","1280"),1280,1500);
    }
    public static Profile parse(String input) throws Invalid {
        if (input==null || input.length()>65536 || input.isEmpty()) fail("Нужен файл .conf размером до 64 КБ.");
        for (char c:input.toCharArray()) if (Character.isISOControl(c) && c!='\n' && c!='\r' && c!='\t') fail("Недопустимый символ в профиле.");
        Map<String,String> i=new LinkedHashMap<>(), p=new LinkedHashMap<>(), section=null;
        int sections=0;
        for (String raw:input.replaceFirst("^\\uFEFF", "").split("\n")) {
            String line=raw.split("#",2)[0].trim();
            if (line.isEmpty() || line.startsWith(";")) continue;
            if (line.equalsIgnoreCase("[Interface]")) {
                if (sections!=0) fail("Нужен один Interface перед Peer.");
                section=i; sections=1; continue;
            }
            if (line.equalsIgnoreCase("[Peer]")) {
                if (sections!=1) fail("Поддерживается один сервер в профиле.");
                section=p; sections=2; continue;
            }
            int equals=line.indexOf('=');
            if (section==null || equals<=0) fail("Неверная структура профиля.");
            String k=line.substring(0,equals).trim().toLowerCase(Locale.ROOT), v=line.substring(equals+1).trim();
            if (!(section==i?INTERFACE:PEER).contains(k)) fail("Неизвестный параметр или команда в профиле.");
            if (v.isEmpty() || section.put(k,v)!=null) fail("Повторяющийся или пустой параметр.");
        }
        for (String k:fields("privatekey address dns headerprotectionkey randomtrailers")) if (!i.containsKey(k)) fail("В профиле отсутствуют параметры AmneziaWG 3.1.");
        for (String k:fields("publickey endpoint allowedips")) if (!p.containsKey(k)) fail("Не указан сервер или маршруты.");
        key(i.get("privatekey")); key(i.get("headerprotectionkey")); key(p.get("publickey"));
        if(p.containsKey("presharedkey")) key(p.get("presharedkey"));
        String[] addr=i.get("address").split("/",-1);
        if(addr.length!=2 || !addr[1].equals("32") || !ipv4(addr[0])) fail("Нужен один IPv4-адрес клиента с маской /32.");
        String[] ep=p.get("endpoint").split(":",-1);
        if(ep.length!=2 || !ipv4(ep[0])) fail("Нужен адрес сервера в формате IPv4:порт.");
        number(ep[1],1,65535);
        String[] dns=i.get("dns").split("\\s*,\\s*",-1);
        if(dns.length>4) fail("Допускается до четырёх DNS-серверов.");
        for(String d:dns) if(!ipv4(d)) fail("DNS должен быть указан IPv4-адресом.");
        String[] routes=p.get("allowedips").split("\\s*,\\s*",-1);
        if(routes.length!=2 || !Arrays.asList(routes).contains("0.0.0.0/0") || !Arrays.asList(routes).contains("::/0")) fail("Нужен полный туннель: 0.0.0.0/0, ::/0.");
        for(Map.Entry<String,String> e:i.entrySet()) {
            String k=e.getKey(),v=e.getValue();
            if(k.matches("jc|jmin|jmax|s[1-4]")) number(v,0,1280);
            if(k.matches("h[1-4]")) range(v,4294967295L);
            if(k.matches("i[1-5]")) {
                if(v.length()>4096 || !v.matches("(<(r [0-9]{1,4}|b 0x([0-9a-fA-F]{2})+)>)+")) fail("Неверный маскировочный пакет.");
            }
            if(k.equals("contentpaddingaddition")) range(v,1280);
            if(k.endsWith("time") || k.endsWith("timeout") || k.equals("maxhandshakeattempts")) range(v,3600);
            if(k.equals("randomtrailers") || k.equals("disablecookies")) if(!v.equals("on")&&!v.equals("off")) fail("Неверный переключатель AmneziaWG.");
        }
        if(!i.get("randomtrailers").equals("on")) fail("Нужен профиль AmneziaWG 3.1 с RandomTrailers = on.");
        if(i.containsKey("jmin")&&i.containsKey("jmax")&&Long.parseLong(i.get("jmin"))>Long.parseLong(i.get("jmax"))) fail("Неверный диапазон размеров пакетов.");
        if(i.containsKey("listenport")) number(i.get("listenport"),0,65535);
        if(p.containsKey("persistentkeepalive")) number(p.get("persistentkeepalive"),0,65535);
        return new Profile(input,i,p);
    }
    public String userspace() throws Invalid {
        StringBuilder s=new StringBuilder();
        // Keys and peer boundary must precede their related options.
        append(s,"privatekey",iface.get("privatekey"));
        for(Map.Entry<String,String> e:iface.entrySet()) if(!fields("privatekey address dns mtu").contains(e.getKey())) append(s,e.getKey(),e.getValue());
        s.append("replace_peers=true\n");
        append(s,"publickey",peer.get("publickey"));
        s.append("replace_allowed_ips=true\nallowed_ip=0.0.0.0/0\nallowed_ip=::/0\n");
        append(s,"endpoint",endpoint);
        append(s,"persistentkeepalive",peer.getOrDefault("persistentkeepalive","25"));
        if(peer.containsKey("presharedkey")) append(s,"presharedkey",peer.get("presharedkey"));
        return s.toString();
    }
    private static void append(StringBuilder s,String k,String v) throws Invalid {
        if(k.endsWith("key")) {
            byte[] b=key(v); StringBuilder h=new StringBuilder(64);
            for(byte n:b) h.append(String.format(Locale.ROOT,"%02x",n&255));
            Arrays.fill(b,(byte)0); v=h.toString();
        }
        if(k.equals("randomtrailers")||k.equals("disablecookies")) v=v.equals("on")?"1":"0";
        s.append(NAMES.getOrDefault(k,k)).append('=').append(v).append('\n');
    }
    private static Set<String> fields(String s) { return new HashSet<>(Arrays.asList(s.split(" "))); }
    private static byte[] key(String s) throws Invalid {
        try {
            byte[] b=Base64.getDecoder().decode(s); int nonzero=0; for(byte n:b) nonzero|=n;
            if(b.length!=32||nonzero==0) throw new IllegalArgumentException();
            return b;
        } catch(IllegalArgumentException e) { throw new Invalid("Один из ключей имеет неверный формат."); }
    }
    String host(){return endpoint.substring(0,endpoint.indexOf(':'));}
    String port(){return endpoint.substring(endpoint.indexOf(':')+1);}
    static boolean publicHost(String s){
        if(s==null||s.length()>15||!ipv4(s))return false;
        String[] n=s.split("\\.");
        int a=Integer.parseInt(n[0]),b=Integer.parseInt(n[1]),c=Integer.parseInt(n[2]);
        return !(a==10||a==100&&b>=64&&b<=127||a==169&&b==254||a==172&&b>=16&&b<=31||
            a==192&&(b==168||b==0&&(c==0||c==2)||b==88&&c==99)||
            a==198&&(b==18||b==19||b==51&&c==100)||a==203&&b==0&&c==113);
    }
    Profile changeHost(String ip,boolean restore)throws Invalid{
        if(ip==null||!(restore?ipv4(ip):publicHost(ip)))fail("Введите публичный IPv4 без пробелов, порта и ведущих нулей.");
        if(host().equals(ip))fail("Этот адрес уже сохранён.");
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("(?im)^[ \\t]*endpoint[ \\t]*=[ \\t]*([0-9.]+):[0-9]+[ \\t]*(?:#[^\\r\\n]*)?$").matcher(config);
        if(!m.find()||!m.group(1).equals(host()))fail("Не удалось определить адрес в профиле.");
        String updated=config.substring(0,m.start(1))+ip+config.substring(m.end(1));
        if(m.find())fail("В профиле несколько адресов сервера.");
        Profile result=parse(updated);
        if(!result.endpoint.equals(ip+":"+port()))fail("Не удалось сохранить порт.");
        return result;
    }
    private static boolean ipv4(String s) {
        String[] parts=s.split("\\.",-1); if(parts.length!=4)return false;
        try { for(String p:parts) { if(!p.matches("0|[1-9][0-9]{0,2}"))return false; number(p,0,255); }
            int first=Integer.parseInt(parts[0]); return first>0&&first<224&&first!=127;
        } catch(Invalid e) { return false; }
    }
    private static long number(String s,long min,long max) throws Invalid {
        try { if(!s.matches("[0-9]+"))throw new NumberFormatException(); long n=Long.parseLong(s); if(n<min||n>max)throw new NumberFormatException(); return n; }
        catch(NumberFormatException e) { throw new Invalid("Число вне допустимого диапазона."); }
    }
    private static void range(String s,long max) throws Invalid {
        String[] a=s.split("-",-1); if(a.length>2)fail("Неверный диапазон.");
        long low=number(a[0],0,max); if(a.length==2&&number(a[1],0,max)<low)fail("Диапазон задан в обратном порядке.");
    }
    private static void fail(String s) throws Invalid { throw new Invalid(s); }
}
