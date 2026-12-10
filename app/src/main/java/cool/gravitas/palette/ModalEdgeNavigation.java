// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette;

import android.app.Dialog;
import android.os.Build;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;
import android.window.OnBackInvokedDispatcher;

/** Dialogs have their own dispatcher: Back dismisses, right-edge Forward stays blocked. */
final class ModalEdgeNavigation {
    static void install(Dialog dialog) {
        if (Build.VERSION.SDK_INT >= 34 && dialog.getWindow() != null) Api34.install(dialog);
    }

    @android.annotation.TargetApi(34)
    private static final class Api34 {
        static void install(Dialog dialog) {
            // An IME registered after the dialog gets Back first while its keyboard is visible.
            dialog.getWindow().getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, new OnBackAnimationCallback() {
                    private boolean right;
                    @Override public void onBackStarted(BackEvent event) { right = event.getSwipeEdge() == BackEvent.EDGE_RIGHT; }
                    @Override public void onBackCancelled() { right = false; }
                    @Override public void onBackInvoked() {
                        boolean forward = right;
                        right = false;
                        if (!forward) dialog.dismiss();
                    }
                });
        }
    }
}
