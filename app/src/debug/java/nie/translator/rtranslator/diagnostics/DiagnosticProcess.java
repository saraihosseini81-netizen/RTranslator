package nie.translator.rtranslator.diagnostics;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** Declares a separate process for the debug instrumentation; never exported. */
public final class DiagnosticProcess extends Service {
    @Override public IBinder onBind(Intent intent) { return null; }
}
