using System;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows.Forms;

namespace IqraWin
{
    internal static class Program
    {
        /// <summary>Message envoyé à la fenêtre déjà ouverte pour la ramener au premier plan.</summary>
        internal static readonly int WmShowMe = NativeMethods.RegisterWindowMessage("TAKBIRA_WINDOWS_SHOWME");

        [STAThread]
        private static void Main()
        {
            bool first;
            using (var mutex = new Mutex(true, @"Local\Takbira.Windows.Instance", out first))
            {
                if (!first)
                {
                    // Takbira est déjà ouverte : on la montre au lieu d'en lancer une deuxième.
                    if (WmShowMe != 0) NativeMethods.PostMessage((IntPtr)NativeMethods.HwndBroadcast, WmShowMe, IntPtr.Zero, IntPtr.Zero);
                    return;
                }
                Application.EnableVisualStyles();
                Application.SetCompatibleTextRenderingDefault(false);
                Application.Run(new MainForm());
                GC.KeepAlive(mutex);
            }
        }
    }

    internal static class NativeMethods
    {
        internal const int HwndBroadcast = 0xffff;

        [DllImport("user32.dll", CharSet = CharSet.Unicode)]
        internal static extern int RegisterWindowMessage(string message);

        [DllImport("user32.dll")]
        [return: MarshalAs(UnmanagedType.Bool)]
        internal static extern bool PostMessage(IntPtr hWnd, int msg, IntPtr wParam, IntPtr lParam);

        [DllImport("dwmapi.dll")]
        internal static extern int DwmSetWindowAttribute(IntPtr hwnd, int attribute, ref int value, int size);
    }
}
