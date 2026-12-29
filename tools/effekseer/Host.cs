// Effekseer 의 녹화 함수를 화면 없이 부른다: Host <efkproj> <나올 곳> <프레임 수> <간격> <크기> <거리> <각도X> <높이> <건너뛸 프레임> <가로 칸>
// 만드는 법: Effekseer 1.80.8 의 Tool/bin 을 복사한 폴더에서 Effekseer.dll 을 이 파일로 바꿔 컴파일한다 (자세히는 gen_effects.py)
using System; using System.IO; using System.Runtime.InteropServices; using Effekseer; using sw = Effekseer.swig; using GUI = Effekseer.GUI;
static class Host {
  [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern IntPtr CreateWindowExW(int ex, string cls, string name, int style, int x, int y, int w, int h, IntPtr p, IntPtr m, IntPtr i, IntPtr l);
  [STAThread] static int Main(string[] a) {
    var ci = System.Globalization.CultureInfo.InvariantCulture; string src = Path.GetFullPath(a[0]), dst = Path.GetFullPath(a[1]);
    int count = int.Parse(a[2]), freq = int.Parse(a[3]), size = int.Parse(a[4]); float dist = float.Parse(a[5], ci), ax = float.Parse(a[6], ci), up = float.Parse(a[7], ci); int skip = int.Parse(a[8]), cols = int.Parse(a[9]);
    var hwnd = CreateWindowExW(0, "STATIC", "efk", unchecked((int)0x80000000), 0, 0, size, size, IntPtr.Zero, IntPtr.Zero, IntPtr.Zero, IntPtr.Zero); // 보이지 않는 창
    Core.Initialize("en"); sw.IO.Initialize(1000);
    var hw = new GUI.HardwareDevice(); if (!hw.Initialize(hwnd, size, size, sw.DeviceType.DirectX11)) { Console.WriteLine("device"); return 1; }
    var v = new GUI.Viewer(hw); GUI.Manager.Viewer = v; if (!v.Initialize(sw.DeviceType.DirectX11)) { Console.WriteLine("viewer"); return 2; }
    if (!Core.LoadFrom(src)) { Console.WriteLine("load"); return 3; }
    v.LoadEffectFunc(); var er = v.EffectRenderer; Console.WriteLine("effect " + (er.GetEffect() != null) + " nodes " + Core.Root.Children.Count);
    var c = v.ViewPointController; c.SetScreenSize(size, size); c.SetProjectionType(sw.ProjectionType.Perspective); c.SetAngleX(ax); c.SetAngleY(0); c.SetDistance(dist); c.SetFocusPosition(new sw.Vector3F(0, up, 0)); c.Update();
    er.ResizeScreen(new sw.Vector2I(size, size)); er.GuideWidth = size; er.GuideHeight = size;
    foreach (var bg in new[] { 0, 255 }) {   // 검은 바탕과 흰 바탕으로 두 번 찍어 투명도를 되살린다
      var p = er.GetParameter(); p.CameraMatrix = c.GetCameraMatrix(); p.ProjectionMatrix = c.GetProjectionMatrix(); var ray = c.GetCameraRay(); p.CameraPosition = ray.Origin; p.CameraFrontDirection = ray.Direction;
      p.BackgroundColor = new sw.Color((byte)bg, (byte)bg, (byte)bg, 255); er.SetParameter(p);
      var rp = new sw.RecordingParameter { Count = count, HorizontalCount = cols, Freq = freq, OffsetFrame = skip, Transparence = sw.TransparenceType.None, Scale = 1 };
      var rec = v.RecordSpriteSheet(dst + "_" + bg + ".png", rp); if (rec == null) { Console.WriteLine("record"); return 4; }
      while (!rec.IsCompleted()) rec.Step(8); rec.End(); rec.Dispose();
    }
    Console.WriteLine("ok"); Console.Out.Flush(); Environment.Exit(0); return 0;
  }
}
