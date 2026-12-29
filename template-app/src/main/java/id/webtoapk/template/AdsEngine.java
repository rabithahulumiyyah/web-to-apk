package id.webtoapk.template;

/**
 * Mesin AdMob. Implementasi nyata ada di src/admob/java dan hanya dikompilasi
 * bila kelompok "admob" dipilih (beserta dependensi ads/UMP-nya). Bila tidak
 * dipilih, src/noadmob/java menyediakan implementasi yang menolak semua
 * method ads dengan pro_group_not_enabled, sehingga APK tanpa AdMob tidak
 * membawa SDK iklan sama sekali.
 */
interface AdsEngine {
    /** Tangani method kelompok admob. Kembalikan true bila method dikenal. */
    boolean handle(String method, BridgeUtil.Args args, ProBridge.Cb cb);

    void destroy();
}
