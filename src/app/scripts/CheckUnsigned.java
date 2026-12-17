import com.android.apksig.ApkVerifier;
import java.io.File;
import java.util.Locale;
import java.util.zip.ZipFile;

// Exit status alone cannot distinguish an absent signature from a broken verifier.
class CheckUnsigned {
    public static void main(String[] args) throws Exception {
        File apk = new File(args[0]);
        try (ZipFile zip = new ZipFile(apk)) {
            if (zip.stream().anyMatch(entry -> entry.getName().toUpperCase(Locale.ROOT)
                    .matches("META-INF/[^/]+\\.(RSA|DSA|EC|SF)"))) {
                throw new IllegalStateException("Unexpected signature material");
            }
        }
        ApkVerifier.Result result = new ApkVerifier.Builder(apk).build().verify();
        if (result.isVerified() || !result.getSignerCertificates().isEmpty()
                || result.getErrors().size() != 1
                || result.getErrors().get(0).getIssue() != ApkVerifier.Issue.JAR_SIG_NO_MANIFEST) {
            throw new IllegalStateException("Expected unsigned APK: " + result.getErrors());
        }
    }
}
