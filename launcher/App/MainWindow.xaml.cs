using System.IO;
using System.Windows;
using System.Windows.Media;
using Microsoft.Win32;
using SayIt.Core;

namespace SayIt.App;

public partial class MainWindow : Window
{
    private readonly Downloads downloads = new();
    private readonly ThemeController theme;
    private bool busy;
    private bool installing;
    private bool validSelection;
    private ReleaseClient.Candidate? Choice => Versions.SelectedItem as ReleaseClient.Candidate;

    public MainWindow()
    {
        InitializeComponent();
        theme = new ThemeController(this, ThemeController.DefaultPreference());
        theme.Load();
        RenderTheme();
        SourceInitialized += (_, _) => theme.ApplyCaption();
        Root.Text = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), ".minecraft");
    }

    private async void Start(object sender, RoutedEventArgs e)
    {
        var args = Environment.GetCommandLineArgs();
        var smokeIndex = Array.IndexOf(args, "--smoke-test");
        if (smokeIndex >= 0)
        {
            await RunSmokeTest(smokeIndex + 1 < args.Length ? args[smokeIndex + 1] : null);
            return;
        }
        await LoadCatalog();
    }

    private void ToggleTheme(object sender, RoutedEventArgs e)
    {
        var saved = theme.Toggle();
        RenderTheme();
        if (!saved) ThemeToggle.ToolTip = "테마를 바꿨어요. 설정을 저장할 수 없어 이번 실행에만 적용됩니다.";
    }

    private void RenderTheme()
    {
        var isDark = theme.Mode == LauncherTheme.Dark;
        ThemeLabel.Text = isDark ? "다크 모드" : "라이트 모드";
        ThemeToggle.ToolTip = isDark ? "라이트 모드로 전환" : "다크 모드로 전환";
        System.Windows.Automation.AutomationProperties.SetName(ThemeToggle,
            isDark ? "현재 다크 모드. 라이트 모드로 전환" : "현재 라이트 모드. 다크 모드로 전환");
        ThemeGlyph.Data = Geometry.Parse(isDark
            ? "M 12,8 C 8,9 4,5 5,1 A 6,6 0 1 0 12,8 Z"
            : "M 10,7 A 3,3 0 1 1 4,7 A 3,3 0 1 1 10,7 M 7,0 V 2 M 7,12 V 14 M 0,7 H 2 M 12,7 H 14 M 2,2 L 3.5,3.5 M 10.5,10.5 L 12,12 M 12,2 L 10.5,3.5 M 3.5,10.5 L 2,12");
    }

    private async void Reload(object sender, RoutedEventArgs e) => await LoadCatalog();

    private async Task LoadCatalog()
    {
        var selected = Choice?.Version;
        Busy(true);
        Status.Text = "배포된 게임 버전을 확인하고 있어요.";
        try
        {
            var list = await new ReleaseClient(downloads).ListAsync();
            Versions.ItemsSource = list;
            Versions.SelectedItem = list.FirstOrDefault(item => item.Version == selected) ?? list.FirstOrDefault();
            Describe();
            if (list.Count == 0) Status.Text = "아직 배포된 호환 버전이 없어요.";
        }
        catch (Exception error) { Status.Text = error.Message; }
        finally { Busy(false); }
    }

    private void Busy(bool value)
    {
        busy = value;
        Versions.IsEnabled = Root.IsEnabled = Refresh.IsEnabled = Browse.IsEnabled = Launch.IsEnabled = !value;
        Install.IsEnabled = !value && validSelection;
    }

    private void Selected(object sender, System.Windows.Controls.SelectionChangedEventArgs e) => Describe();
    private void PathChanged(object sender, System.Windows.Controls.TextChangedEventArgs e) => Describe();

    private void Describe()
    {
        validSelection = false;
        Install.IsEnabled = false;
        if (Choice is not {} entry)
        {
            Target.Text = "";
            return;
        }
        Progress.Value = 0;
        try
        {
            var target = new Installation(Root.Text, entry.Version);
            Target.Text = "전용 게임 폴더  ·  " + target.Instance;
            var current = target.Installed();
            Install.Content = current == null ? "설치하기" : current.BuildNumber < entry.Build ? "업데이트" : "확인 및 복구";
            Status.Text = current == null
                ? "새 프로필을 만들어요. 기존 월드는 그대로 유지됩니다."
                : "설치된 버전  ·  " + current.DisplayVersion;
            validSelection = true;
            Install.IsEnabled = !busy;
        }
        catch (Exception ex)
        {
            Target.Text = ex.Message;
            Status.Text = ex.Message;
            Location.IsExpanded = true;
        }
    }

    private void Pick(object sender, RoutedEventArgs e)
    {
        var picker = new OpenFolderDialog { Title = "공식 Minecraft 폴더 선택" };
        if (picker.ShowDialog(this) == true) Root.Text = picker.FolderName;
    }

    private async void Apply(object sender, RoutedEventArgs e)
    {
        if (Choice is not {} choice || busy || !validSelection) return;
        Busy(true);
        installing = true;
        Progress.Value = 0;
        try
        {
            var target = new Installation(Root.Text, choice.Version);
            var progress = new Progress<InstallProgress>(p =>
            {
                Status.Text = p.Stage;
                Progress.Value = Math.Max(Progress.Value, p.Percent);
            });
            Status.Text = "배포 파일을 확인하고 있어요.";
            var data = await new ReleaseClient(downloads).Fetch(choice);
            await Task.Run(() => new Installer(downloads, WindowsEnvironment.AssertIdle).Install(target, data, progress));
            Install.Content = "확인 및 복구";
            Progress.Value = 100;
            Status.Text = $"설치 완료  ·  공식 런처에서 ‘{target.Name}’ 프로필을 선택하세요.";
        }
        catch (Exception ex) { Status.Text = ex.Message; }
        finally
        {
            installing = false;
            Busy(false);
        }
    }

    private void Open(object sender, RoutedEventArgs e)
    {
        try { WindowsEnvironment.OpenLauncher(null); }
        catch (Exception ex) { Status.Text = ex.Message; }
    }

    private void OnClosing(object? sender, System.ComponentModel.CancelEventArgs e)
    {
        if (installing)
        {
            e.Cancel = true;
            Status.Text = "설치를 마친 뒤 창을 닫아 주세요.";
        }
        else downloads.Dispose();
    }
}
