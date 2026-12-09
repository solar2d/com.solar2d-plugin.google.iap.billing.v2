package plugin.google.iap.billing.v2;

import android.util.Log;

import com.android.billingclient.api.InAppMessageResult;
import com.ansca.corona.CoronaLua;
import com.ansca.corona.CoronaRuntimeTask;
import com.naef.jnlua.LuaState;

// Reports the result of BillingClient.showInAppMessages to Lua as an "inAppMessage" event
public class InAppMessageRuntimeTask implements CoronaRuntimeTask {

    private final InAppMessageResult fResult;
    private final int fListener;

    public InAppMessageRuntimeTask(InAppMessageResult result, int listener) {
        fResult = result;
        fListener = listener;
    }

    @Override
    public void executeUsing(com.ansca.corona.CoronaRuntime runtime) {
        if (fListener == CoronaLua.REFNIL) {
            return;
        }
        LuaState L = runtime.getLuaState();
        try {
            CoronaLua.newEvent(L, "inAppMessage");

            boolean updated = fResult.getResponseCode() == InAppMessageResult.InAppMessageResponseCode.SUBSCRIPTION_STATUS_UPDATED;
            L.pushString(updated ? "subscriptionStatusUpdated" : "noActionNeeded");
            L.setField(-2, "response");

            if (fResult.getPurchaseToken() != null) {
                L.pushString(fResult.getPurchaseToken());
                L.setField(-2, "token");
            }

            CoronaLua.dispatchEvent(L, fListener, 0);
        } catch (Throwable ex) {
            Log.e("Corona", "InAppMessageRuntimeTask: dispatching Google IAP inAppMessage event", ex);
        }
        CoronaLua.deleteRef(L, fListener);
    }
}
