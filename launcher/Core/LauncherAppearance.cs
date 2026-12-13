namespace SayIt.Core;

public enum LauncherTheme { Light, Dark }

public sealed class LauncherAppearance(string path)
{
    public LauncherTheme? Read()
    {
        try
        {
            return File.ReadAllText(path).Trim() switch
            {
                "Light" => LauncherTheme.Light,
                "Dark" => LauncherTheme.Dark,
                _ => null
            };
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { return null; }
    }

    public bool Save(LauncherTheme theme)
    {
        var temp = path + "." + Guid.NewGuid().ToString("N") + ".tmp";
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(path)!);
            File.WriteAllText(temp, theme.ToString());
            File.Move(temp, path, overwrite: true);
            return true;
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { return false; }
        finally
        {
            try { File.Delete(temp); }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
        }
    }
}
