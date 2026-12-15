# Built-in local shell daemon (invoked via app_process by class name)
-keep class com.mtk.keyu.LocalShellDaemon {
    public static void main(java.lang.String[]);
}
-keep class org.conscrypt.** { *; }
-dontwarn org.conscrypt.**
