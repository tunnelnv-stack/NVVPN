using System;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Text.RegularExpressions;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;

namespace FinlandVPN
{
    // The rollback slot is the previous DPAPI blob. It is never listed as a profile.
    internal static class EndpointChange
    {
        static readonly Regex Entry = new Regex(@"(?im)^[ \t]*endpoint[ \t]*=[ \t]*(?<ip>[^:\s]+):(?<port>[0-9]+)[ \t]*(?:#[^\r\n]*)?\r?$",RegexOptions.CultureInvariant);
        internal static string Host(Profile p){return p.Endpoint.Split(':')[0];}
        internal static string Port(Profile p){return p.Endpoint.Split(':')[1];}

        internal static bool PublicV4(string text)
        {
            if(String.IsNullOrEmpty(text)||text.Length>15)return false;
            var parts=text.Split('.');
            if(parts.Length!=4)return false;
            var b=new byte[4];
            for(int i=0;i<4;i++){
                if(!Byte.TryParse(parts[i],NumberStyles.None,CultureInfo.InvariantCulture,out b[i])||
                   b[i].ToString(CultureInfo.InvariantCulture)!=parts[i])return false;
            }
            int a=b[0],c=b[1],d=b[2];
            if(a==0||a==10||a==127||a>=224||a==100&&c>=64&&c<=127||a==169&&c==254||
               a==172&&c>=16&&c<=31||a==192&&c==168||a==198&&(c==18||c==19))return false;
            if(a==192&&c==0&&(d==0||d==2)||a==192&&c==88&&d==99||
               a==198&&c==51&&d==100||a==203&&c==0&&d==113)return false;
            return true;
        }

        static string Target(ProfileStore store,Profile p)
        {
            if(p==null||!Regex.IsMatch(p.Id??"",@"\A[a-f0-9]{32}\z"))throw new UserError("Сначала выберите профиль на странице подключения.");
            string file=Path.Combine(store.Root,p.Id+".dpapi");
            SecureFiles.NoLinks(file);
            SecureFiles.NoLinks(file+".endpoint-undo");
            return file;
        }
        static string Read(string file)
        {
            var info=new FileInfo(file);
            if(!info.Exists||info.Length>200000)throw new UserError("Запись профиля недоступна.");
            return SecureFiles.Decrypt(File.ReadAllBytes(file),DataProtectionScope.CurrentUser);
        }
        static string ChangeHost(string config,string original,string next)
        {
            var matches=Entry.Matches(config);
            if(matches.Count!=1)throw new UserError("В профиле должен быть один адрес сервера.");
            var ip=matches[0].Groups["ip"];
            if(ip.Value!=original)throw new UserError("Адрес уже изменился. Откройте профиль заново.");
            return config.Substring(0,ip.Index)+next+config.Substring(ip.Index+ip.Length);
        }
        internal static string Previous(ProfileStore store,Profile selected)
        {
            try{
                var path=Target(store,selected)+".endpoint-undo";
                if(!File.Exists(path))return null;
                string raw=Read(path);
                int nl=raw.IndexOf('\n');
                if(nl<1)return null;
                var prior=Profile.Parse(raw.Substring(nl+1),raw.Substring(0,nl));
                if(prior.Name!=selected.Name||prior.Endpoint==selected.Endpoint||
                   ChangeHost(prior.Config,Host(prior),Host(selected))!=selected.Config)return null;
                return Host(prior);
            }catch(IOException){return null;}catch(UnauthorizedAccessException){return null;}catch(CryptographicException){return null;}catch(UserError){return null;}
        }
        internal static Profile Save(ProfileStore store,Profile selected,string ip,bool undo)
        {
            string file=Target(store,selected);
            if(undo){
                if(String.IsNullOrEmpty(ip)||ip!=Previous(store,selected))throw new UserError("Предыдущий адрес уже недоступен.");
            }else if(!PublicV4(ip))throw new UserError("Введите публичный IPv4 без порта и пробелов.");
            if(Host(selected)==ip)throw new UserError("Этот адрес уже сохранён.");
            string raw=Read(file);
            int nl=raw.IndexOf('\n');
            if(nl<1)throw new UserError("Профиль повреждён.");
            string prefix=raw.Substring(0,nl+1);
            string rawConfig=raw.Substring(nl+1);
            var existing=Profile.Parse(rawConfig,raw.Substring(0,nl));
            if(existing.Name!=selected.Name||existing.Config!=selected.Config)throw new UserError("Профиль изменился. Откройте его заново.");
            string changed=ChangeHost(rawConfig,Host(selected),ip);
            var next=Profile.Parse(changed,existing.Name);
            if(next.Endpoint!=ip+":"+Port(selected)||next.Config!=ChangeHost(selected.Config,Host(selected),ip))
                throw new UserError("Не удалось сохранить остальные параметры профиля.");
            next.Id=selected.Id;
            string stage=Path.Combine(store.Root,Guid.NewGuid().ToString("N")+".endpoint-new");
            bool staged=false;
            try{
                SecureFiles.NoLinks(stage);
                SecureFiles.WriteNew(stage,SecureFiles.Encrypt(prefix+changed,DataProtectionScope.CurrentUser));
                staged=true;
                if(Read(stage)!=prefix+changed||Read(Target(store,selected))!=raw)
                    throw new UserError("Не удалось подтвердить сохранение. Откройте профиль заново.");
                File.Replace(stage,file,file+".endpoint-undo");
                staged=false;
                return next;
            }finally{if(staged){SecureFiles.NoLinks(stage);File.Delete(stage);}}
        }
    }
}


namespace FinlandVPN
{
    internal sealed partial class SplitWindow
    {
        string activeEndpoint,previousHost,addressMessage;
        bool editingAddress,endpointError;
        Profile restartProfile;
        string restartNic;
        int restartAttempt;
        TextBox ipBox;
        Button editAddress,cancelAddress,undoAddress,applyAddress;

        void SetupServer()
        {
            ipBox=Find<TextBox>("ServerIp");
            editAddress=Find<Button>("ServerEdit");cancelAddress=Find<Button>("ServerCancel");
            undoAddress=Find<Button>("ServerUndo");applyAddress=Find<Button>("ServerApply");
            editAddress.Click+=(s,e)=>Guard(()=>{if(editingAddress)CommitAddress(false);else BeginAddress();});
            cancelAddress.Click+=(s,e)=>EndAddress();
            undoAddress.Click+=(s,e)=>Guard(()=>CommitAddress(true));
            ipBox.KeyDown+=(s,e)=>{
                if(!editingAddress)return;
                if(e.Key==Key.Escape){e.Handled=true;EndAddress();}
                else if(e.Key==Key.Enter){e.Handled=true;Guard(()=>CommitAddress(false));}
            };
            applyAddress.Click+=async(s,e)=>{
                if(preview||editingAddress||stopping||updateInstalling||exitRequested)return;
                var p=profiles.SelectedItem as Profile;
                if(p==null)return;
                if(!busy){await Start(true);return;}
                if(!ready||p.Endpoint==activeEndpoint)return;
                if(MessageBox.Show(Window,"Завершить текущий сеанс и подключиться к "+p.Endpoint+"?\n\nВо время переподключения обычная сеть может быть доступна без VPN.","Переподключение NVVPN",MessageBoxButton.YesNo,MessageBoxImage.Warning,MessageBoxResult.No)!=MessageBoxResult.Yes)return;
                if(!ready||stopping||exitRequested||updateInstalling||p!=profiles.SelectedItem)return;
                restartProfile=p;restartNic=interfaces.SelectedItem as string;
                int attempt=++restartAttempt;
                Stop(false);
                await System.Threading.Tasks.Task.Delay(12000);
                if(attempt==restartAttempt&&restartProfile==p&&stopping){
                    restartProfile=null;restartNic=null;
                    notice.Text="Старый сеанс ещё завершается. Переподключение отменено.";
                    addressMessage="Дождитесь отключения и подключитесь вручную. Второй туннель не запущен.";
                    UpdateServer();
                }
            };
            profiles.SelectionChanged+=(s,e)=>SelectionChanged();
            UpdateServer();
        }
        void SelectionChanged()
        {
            var p=profiles.SelectedItem as Profile;
            previousHost=p==null||preview?null:EndpointChange.Previous(store,p);
            addressMessage=null;endpointError=false;editingAddress=false;
            UpdateServer();
        }
        void BeginAddress()
        {
            if((busy&&!ready)||stopping||updateInstalling||profiles.SelectedItem==null)return;
            editingAddress=true;addressMessage=null;endpointError=false;
            UpdateServer();ipBox.Focus();ipBox.SelectAll();
        }
        void EndAddress()
        {
            editingAddress=false;addressMessage=null;endpointError=false;
            UpdateServer();
        }
        void UpdateServer()
        {
            if(ipBox==null)return;
            UpdateDeleteButton();
            var p=profiles.SelectedItem as Profile;
            bool has=p!=null;
            bool canEdit=has&&(!busy||ready)&&!stopping&&!updateInstalling&&!exitRequested;
            bool pending=ready&&has&&activeEndpoint!=p.Endpoint;
            var name=Find<TextBlock>("ServerName");
            var profile=Find<TextBlock>("ServerProfile");
            // Legacy .conf has no separate server label. Use its display name.
            name.Text=!has?"—":(p.Name.StartsWith("FinlandVPN-",StringComparison.OrdinalIgnoreCase)||
                p.Name.StartsWith("NVVPN Finland ",StringComparison.OrdinalIgnoreCase))?"Финляндия":p.Name;
            profile.Text=has?p.Name:"—";profile.ToolTip=profile.Text;name.ToolTip=name.Text;
            Find<TextBlock>("ServerProfileLabel").Text=ready?"Активный профиль":"Выбранный профиль";
            Find<TextBlock>("ServerState").Text=stopping?"Отключение":ready?"Подключён":busy?"Подключение":endpointError?"Ошибка подключения":"Не подключён";
            if(!editingAddress)ipBox.Text=has?EndpointChange.Host(p):"";
            ipBox.IsReadOnly=!editingAddress;ipBox.BorderBrush=Brush(editingAddress?"#4EE0D7":"#294655");
            Find<TextBox>("ServerPort").Text=has?EndpointChange.Port(p):"—";
            editAddress.IsEnabled=canEdit;editAddress.Content=editingAddress?"Сохранить":"Изменить";
            cancelAddress.Visibility=editingAddress?Visibility.Visible:Visibility.Collapsed;
            undoAddress.Visibility=canEdit&&!editingAddress&&previousHost!=null?Visibility.Visible:Visibility.Collapsed;
            undoAddress.Content="Вернуть "+previousHost;
            applyAddress.Visibility=canEdit&&!editingAddress&&(pending||(!busy&&previousHost!=null))?Visibility.Visible:Visibility.Collapsed;
            applyAddress.Content=ready?"Переподключиться":"Подключиться";
            string shown=ready&&activeEndpoint!=null?activeEndpoint:has?p.Endpoint:null;
            endpoint.Text=shown==null?"Добавьте профиль":shown.Split(':')[0];
            var note=Find<TextBlock>("ServerHint");
            note.Foreground=Brush(endpointError?"#FFB4A9":"#B4C9D2");
            note.Text=!has?"Добавьте профиль на странице «Подключение».":editingAddress?
                "Введите новый IPv4 того же сервера. Порт и ключи сохранятся.":
                pending?"Сейчас используется "+activeEndpoint+". Новый адрес применится при переподключении.":
                addressMessage??"Меняйте адрес только при переезде того же сервера. Порт останется прежним.";
        }
        void CommitAddress(bool undo)
        {
            if(preview||(busy&&!ready)||stopping||updateInstalling||exitRequested)return;
            var p=profiles.SelectedItem as Profile;if(p==null)return;
            string next=undo?previousHost:ipBox.Text;
            if(!undo&&!EndpointChange.PublicV4(next))throw new UserError("Введите публичный IPv4 из четырёх чисел без порта, пробелов и ведущих нулей.");
            if(next==EndpointChange.Host(p))throw new UserError("Этот адрес уже сохранён.");
            if(String.IsNullOrEmpty(next))return;
            string question=(undo?"Вернуть адрес":"Сохранить новый адрес")+" для профиля «"+p.Name+"»?\n\n"+p.Endpoint+"  →  "+next+":"+EndpointChange.Port(p)+"\n\n"+(ready?"Действующий сеанс продолжит работу.":"Подключение не запустится автоматически.");
            if(MessageBox.Show(Window,question,"Адрес подключения",MessageBoxButton.YesNo,MessageBoxImage.Question,MessageBoxResult.No)!=MessageBoxResult.Yes)return;
            if(p!=profiles.SelectedItem||(busy&&!ready)||stopping||exitRequested||updateInstalling)return;
            Profile changed=EndpointChange.Save(store,p,next,undo);
            previousHost=EndpointChange.Host(p);
            p.Config=changed.Config;p.Endpoint=changed.Endpoint;
            editingAddress=false;endpointError=false;
            addressMessage=ready?"Сохранён адрес текущего сеанса.":"Адрес сохранён. Кнопка «Подключиться» здесь использует сохранённые настройки.";
            UpdateServer();
        }
        internal static bool ShouldRestart(bool cleanExit,bool stopped,Profile requested,Profile selected,string nic,string current,bool exiting)
        {
            return cleanExit&&stopped&&!exiting&&requested!=null&&requested==selected&&!String.IsNullOrEmpty(nic)&&nic==current;
        }
        internal static string FailureText(string code)
        {
            if(code=="error:vpn-check")return "Не удалось проверить HTTPS и адрес выхода. Проверьте IP сервера и доступность сети.";
            if(code!=null&&code.StartsWith("error:udp-",StringComparison.Ordinal))return "Сервер ответил по HTTPS, но проверка DNS через VPN не прошла.";
            if(code=="error:awg")return "Не удалось запустить AmneziaWG. Проверьте профиль и сетевой адаптер.";
            if(code=="error:router-start"||code=="error:router-create")return "Сервер ответил, но системный туннель не запустился.";
            return "Соединение не установлено. Проверьте сеть и адрес сервера.";
        }
    }
}

namespace FinlandVPN
{
    internal static class EndpointTests
    {
        internal static void Run(Action<string,Action> test,Action<bool> check,string report)
        {
            test("Endpoint rejects invalid, non-public and noncanonical input",()=>{
                foreach(string bad in new[]{null,""," ","example.org","1","8.8.8","8.8.8.8:8443","::1","1.2.3.256","1.2.3.04","9.9.9.9\n"," 9.9.9.9","0.1.2.3","10.0.0.1","127.0.0.1","169.254.1.2","172.31.0.1","192.168.1.1","100.64.1.1","192.0.2.35","198.18.1.2","224.0.0.1","255.255.255.255"})
                    check(!EndpointChange.PublicV4(bad));
                check(EndpointChange.PublicV4("9.9.9.9"));
            });
            test("Endpoint reconnect requires clean stop, same selection and no exit",()=>{
                var p=new Profile();
                check(SplitWindow.ShouldRestart(true,true,p,p,"Ethernet","Ethernet",false));
                check(!SplitWindow.ShouldRestart(false,true,p,p,"a","a",false));
                check(!SplitWindow.ShouldRestart(true,false,p,p,"a","a",false));
                check(!SplitWindow.ShouldRestart(true,true,p,p,"a","b",false));
                check(!SplitWindow.ShouldRestart(true,true,p,new Profile(),"a","a",false));
                check(!SplitWindow.ShouldRestart(true,true,null,p,"a","a",false));
                check(!SplitWindow.ShouldRestart(true,true,p,p,"a","a",true));
                check(SplitWindow.FailureText("error:vpn-check").Contains("HTTPS")&&SplitWindow.FailureText("error:udp-read").Contains("DNS"));
            });
            Func<byte,string> fake=n=>Convert.ToBase64String(Enumerable.Repeat(n,32).ToArray());
            string sample="[Interface]\nPrivateKey="+fake(1)+"\nAddress=10.14.0.200/32\nDNS=1.1.1.1, 8.8.8.8\nMTU=1280\nJc=5\nJmin=12\nJmax=155\nH1=33\nI1=<r 32>\nHeaderProtectionKey="+fake(2)+"\nRandomTrailers=on\nDisableCookies=on\n[Peer]\nPublicKey="+fake(3)+"\nPresharedKey="+fake(4)+"\nEndpoint=192.0.2.1:8443\nAllowedIPs=0.0.0.0/0, ::/0\nPersistentKeepalive=33\n";
            test("Delete only selected ID, undo and cache, then delete last profile",()=>{
                string root=Path.Combine(Path.GetDirectoryName(Path.GetFullPath(report)),"delete-"+Guid.NewGuid().ToString("N"));
                SecureFiles.DirectoryAcl(root,true,false);
                var store=new ProfileStore(Path.Combine(root,"Profiles"));
                string cache=Path.Combine(root,"Cache");
                SecureFiles.DirectoryAcl(cache,true,false);
                string original=Path.Combine(root,"Demo.conf");
                SecureFiles.WriteNew(original,System.Text.Encoding.UTF8.GetBytes(sample));
                string rules=Path.Combine(root,"rules.dpapi");
                byte[] sentinel=SecureFiles.Encrypt("example.org",DataProtectionScope.CurrentUser);
                SecureFiles.WriteNew(rules,sentinel);
                var a=store.Import(original);
                var b=store.Save(Profile.Parse(sample.Replace("192.0.2.1","192.0.2.2"),"Demo"));
                var old=EndpointChange.Save(store,a,"9.9.9.9",false);
                var keep=EndpointChange.Save(store,b,"8.8.4.4",false);
                string f=Path.Combine(store.Root,old.Id+".dpapi"),g=Path.Combine(store.Root,keep.Id+".dpapi");
                string c=Path.Combine(cache,old.Id+".db"),k=Path.Combine(cache,keep.Id+".db");
                SecureFiles.WriteNew(c,sentinel);SecureFiles.WriteNew(k,sentinel);
                byte[] saved=File.ReadAllBytes(g),prior=File.ReadAllBytes(g+".endpoint-undo");
                bool rejected=false;
                try{SplitWindow.RemoveLocalProfile(store,a);}catch(UserError){rejected=true;}
                check(rejected&&store.List().Count==2);
                bool blocked=false;
                using(File.Open(f,FileMode.Open,FileAccess.Read,FileShare.Read)){
                    try{SplitWindow.RemoveLocalProfile(store,old);}catch(IOException){blocked=true;}
                }
                check(blocked&&File.Exists(f)&&File.Exists(f+".endpoint-undo")&&File.Exists(c));
                check(SplitWindow.RemoveLocalProfile(store,old));
                check(!File.Exists(f)&&!File.Exists(f+".endpoint-undo")&&!File.Exists(c));
                check(new ProfileStore(store.Root).List().Single().Id==keep.Id);
                check(saved.SequenceEqual(File.ReadAllBytes(g))&&prior.SequenceEqual(File.ReadAllBytes(g+".endpoint-undo"))&&sentinel.SequenceEqual(File.ReadAllBytes(k)));
                check(SplitWindow.RemoveLocalProfile(store,keep)&&store.List().Count==0);
                check(File.ReadAllText(original)==sample&&sentinel.SequenceEqual(File.ReadAllBytes(rules)));
                var restored=store.Import(original);
                check(restored.Config==a.Config&&restored.Id!=a.Id);
                check(SplitWindow.RemoveLocalProfile(store,restored)&&store.List().Count==0);
                File.Delete(original);
            });
            test("Endpoint import, DPAPI restart, isolated edit, payload and rollback",()=>{
                string root=Path.Combine(Path.GetDirectoryName(Path.GetFullPath(report)),"endpoint-"+Guid.NewGuid().ToString("N"));
                SecureFiles.DirectoryAcl(root,true,false);
                string path=Path.Combine(root,"Demo.conf");
                var store=new ProfileStore(Path.Combine(root,"Profiles"));
                Profile p;
                SecureFiles.WriteNew(path,System.Text.Encoding.UTF8.GetBytes(sample));
                try{p=store.Import(path);}finally{File.Delete(path);}
                check(p.Endpoint=="192.0.2.1:8443"&&p.Name=="Demo");
                var other=store.Save(Profile.Parse(sample.Replace(":8443",":443"),"Other"));
                string otherPath=Path.Combine(store.Root,other.Id+".dpapi");
                byte[] untouched=File.ReadAllBytes(otherPath);
                string file=Path.Combine(store.Root,p.Id+".dpapi");
                byte[] before=File.ReadAllBytes(file);
                var rules=new SplitRules{mode="except",apps=new[]{@"C:\Apps\Browser.exe"},domains=new[]{"example.org"},subdomains=true,video_compatibility=false};
                string payload=SplitData.Envelope(p,rules,"Ethernet",false);
                string initial=SplitData.Json.Serialize(rules);
                var changed=EndpointChange.Save(store,p,"9.9.9.9",false);
                check(changed.Id==p.Id&&changed.Name==p.Name&&changed.Endpoint=="9.9.9.9:8443");
                check(File.ReadAllBytes(file+".endpoint-undo").SequenceEqual(before));
                var reopened=new ProfileStore(store.Root);
                var next=reopened.Load(p.Id);
                check(next.Config==p.Config.Replace(p.Endpoint,changed.Endpoint)&&next.Dns==p.Dns&&next.Address==p.Address);
                check(reopened.List().Count==2&&File.ReadAllBytes(otherPath).SequenceEqual(untouched));
                check(SplitData.Envelope(next,rules,"Ethernet",false)==payload.Replace("192.0.2.1","9.9.9.9")&&initial==SplitData.Json.Serialize(rules));
                check(EndpointChange.Previous(reopened,next)=="192.0.2.1");
                bool stale=false;try{EndpointChange.Save(store,p,"8.8.4.4",false);}catch(UserError){stale=true;}check(stale);
                foreach(var ip in new[]{"9.9.9.9","invalid","9.9.9.9:443"}){
                    bool rejected=false;try{EndpointChange.Save(store,next,ip,false);}catch(UserError){rejected=true;}
                    check(rejected&&store.Load(p.Id).Config==next.Config);
                }
                var restored=EndpointChange.Save(reopened,next,"192.0.2.1",true);
                check(store.Load(p.Id).Config==p.Config&&restored.Id==p.Id&&EndpointChange.Previous(store,restored)=="9.9.9.9");
                bool blocked=false;
                using(File.Open(file,FileMode.Open,FileAccess.Read,FileShare.Read)){
                    try{EndpointChange.Save(store,restored,"8.8.4.4",false);}catch(IOException){blocked=true;}
                }
                check(blocked&&store.Load(p.Id).Config==p.Config&&Directory.GetFiles(store.Root,"*.endpoint-new").Length==0);
                check(EndpointChange.Previous(store,restored)=="9.9.9.9");
                var alt=EndpointChange.Save(store,other,"8.8.4.4",false);
                check(alt.Endpoint=="8.8.4.4:443"&&store.Load(p.Id).Config==p.Config&&store.List().Count==2);
            });
        }
    }
}
