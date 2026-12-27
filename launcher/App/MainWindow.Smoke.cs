using System.IO;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using SayIt.Core;

namespace SayIt.App;

public partial class MainWindow
{
    private async Task RunSmokeTest(string? outputDirectory)
    {
        try
        {
            Versions.Items.Add(new ReleaseClient.Candidate("26.4", 4, "", "", ""));
            Versions.Items.Add(new ReleaseClient.Candidate("26.4.1", 2, "", "", ""));
            Versions.SelectedIndex = 0;
            Ensure(Install.IsEnabled && Target.Text.Contains("SayIt_26.4"), "Version selection");
            Ensure(HeroArt.ImageSource is BitmapSource { PixelWidth: >= 1000 }, "Embedded hero image");
            Ensure(Icon is BitmapSource { PixelWidth: >= 16 }, "Window icon");
            VerifyExecutableIcons();
            foreach (var mode in new[] { LauncherTheme.Light, LauncherTheme.Dark })
            {
                theme.Apply(mode);
                RenderTheme();
                await Dispatcher.Yield(DispatcherPriority.ApplicationIdle);
                UpdateLayout();
                var color = ((SolidColorBrush)((System.Windows.Controls.DockPanel)Content).Background).Color;
                Ensure(mode == LauncherTheme.Dark ? color.R < 64 : color.R > 192, "Theme resource update");
                Ensure(Versions.Template.FindName("PART_Popup", Versions) is not null, "Version selector template");
                Ensure(ThemeLabel.Text == (mode == LauncherTheme.Dark ? "다크 모드" : "라이트 모드"), "Theme label");
                if (outputDirectory is not null) Capture(outputDirectory, mode);
            }

            Versions.IsDropDownOpen = true;
            await Dispatcher.Yield(DispatcherPriority.ApplicationIdle);
            Ensure(Versions.Template.FindName("PART_Popup", Versions)
                is System.Windows.Controls.Primitives.Popup { IsOpen: true }, "Version popup open");
            Versions.IsDropDownOpen = false;
            Versions.SelectedIndex = 1;
            Ensure(Target.Text.Contains("SayIt_26.4.1"), "Version changed");
            Location.IsExpanded = true;
            var validRoot = Root.Text;
            Root.Text = "relative";
            Ensure(!Install.IsEnabled && Location.IsExpanded, "Invalid folder guard");
            Root.Text = validRoot;
            Ensure(Install.IsEnabled, "Valid path restored");
            Application.Current.Shutdown(0);
        }
        catch (Exception error)
        {
            if (outputDirectory is not null)
                File.WriteAllText(Path.Combine(Directory.CreateDirectory(outputDirectory).FullName, "smoke-error.txt"), error.ToString());
            Application.Current.Shutdown(1);
        }
    }

    private void Capture(string dir, LauncherTheme mode)
    {
        var visual = (FrameworkElement)Content;
        var bitmap = new RenderTargetBitmap((int)Math.Ceiling(visual.ActualWidth), (int)Math.Ceiling(visual.ActualHeight),
            96, 96, PixelFormats.Pbgra32);
        bitmap.Render(visual);
        var encoder = new PngBitmapEncoder();
        encoder.Frames.Add(BitmapFrame.Create(bitmap));
        using var output = File.Create(Path.Combine(Directory.CreateDirectory(dir).FullName, $"launcher-{mode.ToString().ToLowerInvariant()}.png"));
        encoder.Save(output);
    }

    private static void VerifyExecutableIcons()
    {
        var large = new IntPtr[1];
        var small = new IntPtr[1];
        try
        {
            var count = ExtractIconEx(Environment.ProcessPath!, 0, large, small, 1);
            Ensure(count is > 0 and < uint.MaxValue && large[0] != IntPtr.Zero && small[0] != IntPtr.Zero, "Executable icons");
        }
        finally
        {
            if (large[0] != IntPtr.Zero) DestroyIcon(large[0]);
            if (small[0] != IntPtr.Zero) DestroyIcon(small[0]);
        }
    }

    private static void Ensure(bool value, string message)
    {
        if (!value) throw new IOException(message);
    }

    [DllImport("shell32.dll", EntryPoint = "ExtractIconExW", CharSet = CharSet.Unicode)]
    private static extern uint ExtractIconEx(string file, int index, [Out] IntPtr[] large, [Out] IntPtr[] small, uint count);

    [DllImport("user32.dll")]
    private static extern bool DestroyIcon(IntPtr icon);
}
