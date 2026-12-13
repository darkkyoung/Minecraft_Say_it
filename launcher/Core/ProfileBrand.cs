namespace SayIt.Core;

internal static class ProfileBrand
{
    private static readonly Lazy<string> Data = new(() =>
    {
        using var png = typeof(ProfileBrand).Assembly.GetManifestResourceStream("SayIt.ProfileIcon.png")
            ?? throw new InvalidOperationException("Missing embedded Say It! profile icon.");
        using var data = new MemoryStream();
        png.CopyTo(data);
        return "data:image/png;base64," + Convert.ToBase64String(data.ToArray());
    });

    public static string Icon => Data.Value;
}
