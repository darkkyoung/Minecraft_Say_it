using System.IO;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Interop;
using System.Windows.Media;
using Microsoft.Win32;
using SayIt.Core;

namespace SayIt.App;

internal sealed class ThemeController(Window window, LauncherAppearance preference)
{
    public static LauncherAppearance DefaultPreference() => new(Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "SayIt", "Launcher", "theme.txt"));

    public LauncherTheme Mode { get; private set; }
    private ResourceDictionary? palette;

    public void Load() => Apply(preference.Read() ?? SystemTheme());

    public bool Toggle()
    {
        Apply(Mode == LauncherTheme.Dark ? LauncherTheme.Light : LauncherTheme.Dark);
        return preference.Save(Mode);
    }

    public void Apply(LauncherTheme mode)
    {
        // Load the new palette before replacing the active one.
        var next = new ResourceDictionary { Source = new Uri($"Themes/{mode}.xaml", UriKind.Relative) };
        var dictionaries = window.Resources.MergedDictionaries;
        if (palette is null) dictionaries.Add(next);
        else dictionaries[dictionaries.IndexOf(palette)] = next;
        palette = next;
        Mode = mode;
        ApplyCaption();
    }

    public void ApplyCaption()
    {
        var hwnd = new WindowInteropHelper(window).Handle;
        if (hwnd == IntPtr.Zero || SystemParameters.HighContrast) return;
        int dark = Mode == LauncherTheme.Dark ? 1 : 0;
        int background = ColorRef(((SolidColorBrush)window.FindResource("PageBrush")).Color);
        int foreground = ColorRef(((SolidColorBrush)window.FindResource("TextBrush")).Color);
        if (DwmSetWindowAttribute(hwnd, 20, ref dark, sizeof(int)) < 0)
            DwmSetWindowAttribute(hwnd, 19, ref dark, sizeof(int));
        DwmSetWindowAttribute(hwnd, 35, ref background, sizeof(int));
        DwmSetWindowAttribute(hwnd, 36, ref foreground, sizeof(int));
    }

    private static int ColorRef(Color c) => c.R | (c.G << 8) | (c.B << 16);

    private static LauncherTheme SystemTheme()
    {
        try
        {
            var preference = Registry.GetValue(
                @"HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize",
                "AppsUseLightTheme", 0);
            return preference is 1 ? LauncherTheme.Light : LauncherTheme.Dark;
        }
        catch (Exception e) when (e is UnauthorizedAccessException or System.Security.SecurityException or IOException)
        {
            return LauncherTheme.Dark;
        }
    }

    [DllImport("dwmapi.dll")]
    private static extern int DwmSetWindowAttribute(IntPtr window, int attribute, ref int value, int size);
}
