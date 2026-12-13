using System.IO;
using System.Windows;
using Microsoft.Win32;
using SayIt.Core;

namespace SayIt.App;

public partial class MainWindow : Window
{
    readonly Downloads downloads = new();
    bool installing;
    ReleaseClient.Candidate? Choice => Versions.SelectedItem as ReleaseClient.Candidate;
    public MainWindow() {
        InitializeComponent();
        Root.Text=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),".minecraft");
    }
    async void Start(object sender,RoutedEventArgs e) {
        if (Environment.GetCommandLineArgs().Contains("--smoke-test")) {
            Versions.Items.Add(new ReleaseClient.Candidate("26.4",1,"","",""));
            Versions.SelectedIndex=0;
            UpdateLayout();
            Application.Current.Shutdown(Install.IsEnabled && Target.Text.Contains("SayIt_26.4") ? 0 : 1);
            return;
        }
        await LoadCatalog();
    }
    async void Reload(object sender,RoutedEventArgs e) => await LoadCatalog();
    async Task LoadCatalog() {
        Busy(true);
        Status.Text="배포된 게임 버전을 확인하고 있습니다.";
        try {
            var list=await new ReleaseClient(downloads).ListAsync();
            Versions.ItemsSource=list;
            Versions.SelectedIndex=0;
            Status.Text="호환 빌드 "+list.Count+"개를 찾았습니다. 목록에서 원하는 버전을 선택하세요.";
        } catch(Exception error) { Status.Text=error.Message; }
        finally { Busy(false); }
    }
    void Busy(bool value) {
        Versions.IsEnabled=Root.IsEnabled=Refresh.IsEnabled=Browse.IsEnabled=Launch.IsEnabled=!value;
        Install.IsEnabled=!value && Choice!=null;
    }
    void Selected(object sender,System.Windows.Controls.SelectionChangedEventArgs e) => Describe();
    void PathChanged(object sender,System.Windows.Controls.TextChangedEventArgs e) => Describe();
    void Describe() {
        if (Choice is not {} entry) return;
        Progress.Value=0;
        try {
            var target=new Installation(Root.Text,entry.Version);
            Target.Text="전용 폴더   "+target.Instance;
            var current=target.Installed();
            Install.Content=current==null?"설치하기":current.BuildNumber<entry.Build?"업데이트":"확인 및 복구";
            Status.Text=current==null?"새 프로필을 만듭니다. 기존 월드는 그대로 유지됩니다.":"설치된 버전   "+current.DisplayVersion;
            Install.IsEnabled=Refresh.IsEnabled;
        } catch(Exception ex) { Install.IsEnabled=false; Target.Text=ex.Message; }
    }
    void Pick(object sender,RoutedEventArgs e) {
        var picker=new OpenFolderDialog { Title="공식 Minecraft 폴더 선택" };
        if (picker.ShowDialog()==true) Root.Text=picker.FolderName;
    }
    async void Apply(object sender,RoutedEventArgs e) {
        if (Choice is not {} choice) return;
        Busy(true);
        installing=true;
        try {
            var target=new Installation(Root.Text,choice.Version);
            var progress=new Progress<InstallProgress>(p=>{
                Status.Text=p.Stage;
                Progress.Value=p.Percent;
            });
            Status.Text="배포 파일의 무결성을 확인하고 있습니다.";
            var data=await new ReleaseClient(downloads).Fetch(choice);
            await Task.Run(()=>new Installer(downloads,WindowsEnvironment.AssertIdle).Install(target,data,progress));
            Install.Content="확인 및 복구";
            Progress.Value=100;
            Status.Text=$"설치 완료   ·   공식 런처에서 ‘{target.Name}’ 프로필을 선택하세요.";
        } catch(Exception ex) { Status.Text=ex.Message; }
        finally { installing=false; Busy(false); }
    }
    void Open(object sender,RoutedEventArgs e) {
        try { WindowsEnvironment.OpenLauncher(null); } catch(Exception ex) { Status.Text=ex.Message; }
    }
    void OnClosing(object? sender,System.ComponentModel.CancelEventArgs e) {
        if (installing) { e.Cancel=true; Status.Text="설치를 마친 뒤 창을 닫아 주세요."; }
        else downloads.Dispose();
    }
}
