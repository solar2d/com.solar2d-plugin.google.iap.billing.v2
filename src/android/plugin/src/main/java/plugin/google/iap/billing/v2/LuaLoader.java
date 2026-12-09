package plugin.google.iap.billing.v2;

import android.util.Base64;
import android.util.Log;

import com.android.billingclient.api.AcknowledgePurchaseParams;
import com.android.billingclient.api.AcknowledgePurchaseResponseListener;
import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClient.BillingResponseCode;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.ConsumeParams;
import com.android.billingclient.api.ConsumeResponseListener;
import com.android.billingclient.api.InAppMessageParams;
import com.android.billingclient.api.InAppMessageResponseListener;
import com.android.billingclient.api.InAppMessageResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.ProductDetailsResponseListener;
import com.android.billingclient.api.QueryProductDetailsResult;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.PurchasesResponseListener;
import com.android.billingclient.api.PurchasesUpdatedListener;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;
import com.ansca.corona.CoronaActivity;
import com.ansca.corona.CoronaEnvironment;
import com.ansca.corona.CoronaLua;
import com.ansca.corona.CoronaRuntime;
import com.ansca.corona.CoronaRuntimeTask;
import com.ansca.corona.CoronaRuntimeTaskDispatcher;
import com.ansca.corona.purchasing.StoreServices;
import com.naef.jnlua.JavaFunction;
import com.naef.jnlua.LuaState;
import com.naef.jnlua.LuaType;
import com.naef.jnlua.NamedJavaFunction;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

import plugin.google.iap.billing.v2.util.Security;

@SuppressWarnings({"unused", "RedundantSuppression"})
public class LuaLoader implements JavaFunction, PurchasesUpdatedListener {
    private int fLibRef;
    private int fListener;
    private CoronaRuntimeTaskDispatcher fDispatcher;
    private boolean fSetupSuccessful;
    private String fLicenseKey;
    private BillingClient fBillingClient;
    private static final HashMap<String, ProductDetails> fCachedProductDetails = new HashMap<String, ProductDetails>();

    private final HashSet<String> fConsumedPurchases = new HashSet<String>();
    private final HashSet<String> fAcknowledgedPurchases = new HashSet<String>();

    private final QueryPurchasesParams INAPP = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build();
    private final QueryPurchasesParams SUBS =  QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build();
    private int numOfRestoreResults = 0; //Used to make sure both restore events run
    private HashSet<Purchase> cachePurchases = null; //Used for Async Events

    // Updated replacement modes for PBL 8
    private static final HashMap<String, Number> prorationMode = new HashMap<String, Number>(){{
        put("unknownSubscriptionUpgrade", BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.UNKNOWN_REPLACEMENT_MODE);
        put("deferred", BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.DEFERRED);
        put("immediateAndChargeFullPrice", BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.CHARGE_FULL_PRICE);
        put("immediateAndChargeProratedPrice", BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.CHARGE_PRORATED_PRICE);
        put("immediateWithoutProration", BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.WITHOUT_PRORATION);
        put("immediateWithTimeProration", BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.WITH_TIME_PRORATION);
    }};

    // Replacement modes for one product of a purchase (SubscriptionProductReplacementParams, Billing Library 8.1+),
    // used when subscriptionUpdate.oldProductIdentifier is given. Same Lua names as above, but the library's
    // numbers differ between the two sets, so they cannot share a table
    private static final HashMap<String, Integer> productReplacementMode = new HashMap<String, Integer>(){{
        put("unknownSubscriptionUpgrade", BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode.UNKNOWN_REPLACEMENT_MODE);
        put("deferred", BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode.DEFERRED);
        put("immediateAndChargeFullPrice", BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode.CHARGE_FULL_PRICE);
        put("immediateAndChargeProratedPrice", BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode.CHARGE_PRORATED_PRICE);
        put("immediateWithoutProration", BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode.WITHOUT_PRORATION);
        put("immediateWithTimeProration", BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode.WITH_TIME_PRORATION);
        put("keepExisting", BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode.KEEP_EXISTING);
    }};

    // What the Lua caller asked for when buying a subscription: which offer, and what it replaces
    private static class PurchaseChoice {
        String basePlanId;
        String offerToken;
        String offerId;
        String offerTag;
        String oldProductId;
        String replacementModeName;
    }

    static String GetPurchaseType(String productId) {
        ProductDetails details = fCachedProductDetails.get(productId);
        if (details != null) {
            return details.getProductType();
        }
        return "unknown";
    }

    private boolean initSuccessful() {
        return fBillingClient != null && fSetupSuccessful;
    }

    /**
     * Warning! This method is not called on the main UI thread.
     */
    @Override
    public int invoke(LuaState L) {
        fDispatcher = new CoronaRuntimeTaskDispatcher(L);

        fSetupSuccessful = false;

        // Add functions to library
        NamedJavaFunction[] luaFunctions = new NamedJavaFunction[]{
                new InitWrapper(),
                new LoadProductsWrapper(),
                new PurchaseWrapper(),
                new ConsumePurchaseWrapper(),
                new PurchaseSubscriptionWrapper(),
                new FinishTransactionWrapper(),
                new RestoreWrapper(),
                new ShowInAppMessagesWrapper(),
        };

        String libName = L.toString(1);
        L.register(libName, luaFunctions);

        L.pushValue(-1);
        fLibRef = L.ref(LuaState.REGISTRYINDEX);

        L.pushBoolean(true);
        L.setField(-2, "canLoadProducts");

        L.pushBoolean(true);
        L.setField(-2, "canMakePurchases");

        L.pushBoolean(false);
        L.setField(-2, "isActive");

        L.pushBoolean(false);
        L.setField(-2, "canPurchaseSubscriptions");

        L.pushString(StoreServices.getTargetedAppStoreName());
        L.setField(-2, "target");

        return 1;
    }

    @Override
    public void onPurchasesUpdated(BillingResult billingResult, List<Purchase> list) {
        // Play answers a purchase flow with OK and no purchase when nothing was bought now, as for a subscription
        // replacement deferred to the renewal date. Report it, so the app is not left waiting for a transaction
        if (billingResult.getResponseCode() == BillingResponseCode.OK && (list == null || list.isEmpty())) {
            fDispatcher.send(new StoreTransactionRuntimeTask(null, "noPurchase", fListener));
            return;
        }
        dispatchPurchases(billingResult, list);
    }

    // Sends one storeTransaction event per purchase (a purchase flow's result, or the purchases a restore found)
    private void dispatchPurchases(BillingResult billingResult, List<Purchase> list) {
        if (list != null) {
            for (Purchase purchase : list) {
                if (Security.verifyPurchase(fLicenseKey, purchase.getOriginalJson(), purchase.getSignature())) {
                    fDispatcher.send(new StoreTransactionRuntimeTask(purchase, billingResult, fListener));
                } else {
                    Log.e("Corona", "Signature verification failed!");
                    fDispatcher.send(new StoreTransactionRuntimeTask(purchase, "verificationFailed", fListener));
                }
            }
        } else {
            fDispatcher.send(new StoreTransactionRuntimeTask(null, billingResult, fListener));
        }
    }

    private int init(LuaState L) {
        int listenerIndex = 1;

        L.getGlobal("require");
        L.pushString("config");
        L.call(1, LuaState.MULTRET);

        //gets the application table
        L.getGlobal("application");
        if (L.type(-1) == LuaType.TABLE) {
            //push the license table to the top of the stack
            L.getField(-1, "license");
            if (L.type(-1) == LuaType.TABLE) {
                //push the google table to the top of the stack
                L.getField(-1, "google");
                if (L.type(-1) == LuaType.TABLE) {
                    //gets the key field from the google table
                    L.getField(-1, "key");
                    if (L.type(-1) == LuaType.STRING) {
                        fLicenseKey = L.toString(-1);
                    }
                    L.pop(1);
                }
                L.pop(1);
            }
            L.pop(1);
        }
        L.pop(1);

        // Skip an initial string parameter if present to be compatible with old store.init() API
        if (L.type(listenerIndex) == LuaType.STRING) {
            listenerIndex++;
        }

        fListener = CoronaLua.REFNIL;
        if (CoronaLua.isListener(L, listenerIndex, "storeTransaction")) {
            fListener = CoronaLua.newRef(L, listenerIndex);
        }

        CoronaActivity activity = CoronaEnvironment.getCoronaActivity();
        if (activity != null) {
            //if billing client exist, end/cancel it, or we will get multiple callbacks
            if(fBillingClient != null){
                fBillingClient.endConnection();
            }

            // Updated for PBL 8: Use PendingPurchasesParams
            PendingPurchasesParams pendingPurchasesParams = PendingPurchasesParams.newBuilder()
                    .enableOneTimeProducts()
                    .enablePrepaidPlans()
                    .build();

            fBillingClient = BillingClient.newBuilder(activity)
                    .enablePendingPurchases(pendingPurchasesParams)
                    .setListener(this)
                    .build();

            fBillingClient.startConnection(new BillingClientStateListener() {
                int listener;

                {
                    listener = fListener;
                }

                @Override
                public void onBillingSetupFinished(BillingResult billingResult) {
                    if (listener != CoronaLua.REFNIL) {
                        InitRuntimeTask task = new InitRuntimeTask(billingResult, listener, fLibRef);
                        fDispatcher.send(task);
                    }
                    listener = CoronaLua.REFNIL;
                    fSetupSuccessful = billingResult.getResponseCode() == BillingResponseCode.OK;
                }

                @Override
                public void onBillingServiceDisconnected() {
                    // The PBL 8 can automatically reconnect when API calls are made
                    // No action needed here for automatic reconnection
                    fSetupSuccessful = false;
                }
            });
        } else {
            fBillingClient = null;
        }

        return 0;
    }

    private int loadProducts(LuaState L) {
        if (!initSuccessful()) {
            Log.w("Corona", "Please call init before trying to load products.");
            return 0;
        }

        int managedProductsTableIndex = 1;
        int listenerIndex = 2;

        final HashSet<String> managedProducts = new HashSet<String>();
        List<QueryProductDetailsParams.Product> inAppProductsList = new ArrayList<>();
        if (L.isTable(managedProductsTableIndex)) {
            int managedProductsLength = L.length(managedProductsTableIndex);
            for (int i = 1; i <= managedProductsLength; i++) {
                L.rawGet(managedProductsTableIndex, i);
                if (L.type(-1) == LuaType.STRING) {
                    managedProducts.add(L.toString(-1));
                    QueryProductDetailsParams.Product myProduct = QueryProductDetailsParams.Product.newBuilder()
                            .setProductId(L.toString(-1))
                            .setProductType(BillingClient.ProductType.INAPP)
                            .build();
                    inAppProductsList.add(myProduct);
                }
                L.pop(1);
            }
        } else {
            Log.e("Corona", "Missing product table to store.loadProducts");
        }

        final HashSet<String> subscriptionProducts = new HashSet<String>();
        List<QueryProductDetailsParams.Product> SubProductsList = new ArrayList<>();
        if (!CoronaLua.isListener(L, listenerIndex, "productList") && L.isTable(listenerIndex)) {
            int subscriptionProductsLength = L.length(listenerIndex);
            for (int i = 1; i <= subscriptionProductsLength; i++) {
                L.rawGet(listenerIndex, i);
                if (L.type(-1) == LuaType.STRING) {
                    subscriptionProducts.add(L.toString(-1));
                    QueryProductDetailsParams.Product myProduct = QueryProductDetailsParams.Product.newBuilder()
                            .setProductId(L.toString(-1))
                            .setProductType(BillingClient.ProductType.SUBS)
                            .build();
                    SubProductsList.add(myProduct);
                }
                L.pop(1);
            }
            listenerIndex++;
        }

        final int listener = CoronaLua.isListener(L, listenerIndex, "productList") ? CoronaLua.newRef(L, listenerIndex) : CoronaLua.REFNIL;
        final List<ProductDetails> allDetails = new ArrayList<ProductDetails>();
        final BillingResult.Builder result = BillingResult.newBuilder().setResponseCode(BillingResponseCode.OK);

        final BillingUtils.SynchronizedWaiter waiter = new BillingUtils.SynchronizedWaiter();
        final ProductDetailsResponseListener responder = new ProductDetailsResponseListener() {
            @Override
            public void onProductDetailsResponse(BillingResult billingResult, QueryProductDetailsResult queryProductDetailsResult) {
                if (billingResult.getResponseCode() != BillingResponseCode.OK && result.build().getResponseCode() == BillingResponseCode.OK) {
                    result.setResponseCode(billingResult.getResponseCode());
                    result.setDebugMessage(billingResult.getDebugMessage());
                }
                List<ProductDetails> list = queryProductDetailsResult.getProductDetailsList();
                if (list != null) {
                    allDetails.addAll(list);
                    for (ProductDetails details : list) {
                        fCachedProductDetails.put(details.getProductId(), details);
                    }
                }
                waiter.Hit();
            }
        };

        int tasks = 0;
        if(!inAppProductsList.isEmpty()){
            tasks++;
            QueryProductDetailsParams detailsParams = QueryProductDetailsParams.newBuilder()
                    .setProductList(inAppProductsList)
                    .build();
            fBillingClient.queryProductDetailsAsync(detailsParams, responder);
        }
        if(!SubProductsList.isEmpty()){
            tasks++;
            QueryProductDetailsParams detailsParams = QueryProductDetailsParams.newBuilder()
                    .setProductList(SubProductsList)
                    .build();
            fBillingClient.queryProductDetailsAsync(detailsParams, responder);
        }

        waiter.Set(tasks, new Runnable() {
            @Override
            public void run() {
                fDispatcher.send(new ProductListRuntimeTask(allDetails, managedProducts, subscriptionProducts, result.build(), listener));
            }
        });

        return 0;
    }

    private int restore(LuaState L) {
        if (!initSuccessful()) {
            Log.w("Corona", "Please call init before trying to restore products.");
            return 0;
        }
        numOfRestoreResults = 0;

        final BillingResult.Builder res = BillingResult.newBuilder().setResponseCode(BillingResponseCode.OK);
        final ArrayList<Purchase> purchases = new ArrayList<Purchase>();

        final CoronaRuntimeTask restoreCompletedTask = new CoronaRuntimeTask() {
            @Override
            public void executeUsing(CoronaRuntime coronaRuntime) {
                if (fListener == CoronaLua.REFNIL || numOfRestoreResults < 2) {
                    return;
                }
                LuaState L = coronaRuntime.getLuaState();
                try {
                    CoronaLua.newEvent(L, "storeTransaction");
                    L.newTable();

                    L.pushString("restore");
                    L.setField(-2, "type");

                    L.pushString("restoreCompleted");
                    L.setField(-2, "state");

                    L.setField(-2, "transaction");

                    CoronaLua.dispatchEvent(L, fListener, 0);
                } catch (Exception ex) {
                    Log.e("Corona", "StoreTransactionRuntimeTask: dispatching Google IAP storeTransaction event", ex);
                }
            }
        };

        fBillingClient.queryPurchasesAsync(SUBS, new PurchasesResponseListener() {
            @Override
            public void onQueryPurchasesResponse(BillingResult billingResult, List<Purchase> list) {
                if (res.build().getResponseCode() == BillingResponseCode.OK) {
                    res.setResponseCode(billingResult.getResponseCode());
                    res.setDebugMessage(billingResult.getDebugMessage());
                }
                if(list != null){
                    purchases.addAll(list);
                }

                if(numOfRestoreResults >= 1){
                    dispatchPurchases(res.build(), res.build().getResponseCode() == BillingResponseCode.OK ? purchases : null);
                    fDispatcher.send(restoreCompletedTask);
                }
                numOfRestoreResults = numOfRestoreResults + 1;
            }
        });

        fBillingClient.queryPurchasesAsync(INAPP, new PurchasesResponseListener() {
            @Override
            public void onQueryPurchasesResponse(BillingResult billingResult, List<Purchase> list) {
                numOfRestoreResults = numOfRestoreResults + 1;
                if (res.build().getResponseCode() == BillingResponseCode.OK) {
                    res.setResponseCode(billingResult.getResponseCode());
                    res.setDebugMessage(billingResult.getDebugMessage());
                }
                if(list != null){
                    purchases.addAll(list);
                }
                if(numOfRestoreResults >= 1){
                    dispatchPurchases(res.build(), res.build().getResponseCode() == BillingResponseCode.OK ? purchases : null);
                    fDispatcher.send(restoreCompletedTask);
                }
                numOfRestoreResults = numOfRestoreResults + 1;
            }
        });

        return 0;
    }

    private int purchaseType(LuaState L, final QueryPurchasesParams type) {
        if (!initSuccessful()) {
            Log.w("Corona", "Please call init before trying to purchase products.");
            return 0;
        }

        final String productId;
        if (L.type(1) == LuaType.STRING) {
            productId = L.toString(1);
        } else {
            productId = null;
        }
        final int hashFlags = Base64.NO_PADDING | Base64.URL_SAFE | Base64.NO_CLOSE | Base64.NO_WRAP;
        String productIdType = "inapp";
        if (productId == null) return 0;

        final BillingFlowParams.Builder purchaseParams = BillingFlowParams.newBuilder();
        final BillingFlowParams.SubscriptionUpdateParams.Builder subscriptionUpdateBuilder = BillingFlowParams.SubscriptionUpdateParams.newBuilder();
        final PurchaseChoice choice = new PurchaseChoice();
        String previousSubscriptionPurchaseToken = null;

        if(L.isTable(2)) {
            L.getField(2, "accountId");
            if(L.type(-1) == LuaType.STRING) {
                try {
                    String s = L.toString(-1);
                    String hashed = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(s.getBytes()), hashFlags);
                    purchaseParams.setObfuscatedAccountId(hashed);
                } catch (Throwable err) {
                    Log.e("Corona", "Error while hashing accountId: " + err.toString());
                }
            }
            L.pop(1);

            L.getField(2, "profileId");
            if(L.type(-1) == LuaType.STRING) {
                try {
                    String s = L.toString(-1);
                    String hashed = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(s.getBytes()), hashFlags);
                    purchaseParams.setObfuscatedProfileId(hashed);
                } catch (Throwable err) {
                    Log.e("Corona", "Error while hashing profileId: " + err.toString());
                }
            }
            L.pop(1);

            L.getField(2, "obfuscatedAccountId");
            if(L.type(-1) == LuaType.STRING) {
                purchaseParams.setObfuscatedAccountId(L.toString(-1));
            }
            L.pop(1);

            L.getField(2, "obfuscatedProfileId");
            if(L.type(-1) == LuaType.STRING) {
                purchaseParams.setObfuscatedProfileId(L.toString(-1));
            }
            L.pop(1);

            L.getField(2, "offerPersonalized");
            if(L.type(-1) == LuaType.BOOLEAN) {
                purchaseParams.setIsOfferPersonalized(L.toBoolean(-1));
            }
            L.pop(1);

            // Which offer of a subscription to buy. With none of these the base plan is bought
            choice.basePlanId = optString(L, 2, "basePlanId");
            choice.offerToken = optString(L, 2, "offerToken");
            choice.offerId = optString(L, 2, "offerId");
            choice.offerTag = optString(L, 2, "offerTag");

            L.getField(2, "subscriptionUpdate");
            if(L.type(-1) == LuaType.TABLE) {
                L.getField(-1, "purchaseToken");
                if(L.type(-1) == LuaType.STRING) {
                    previousSubscriptionPurchaseToken = L.toString(-1);
                    subscriptionUpdateBuilder.setOldPurchaseToken(previousSubscriptionPurchaseToken);
                }
                L.pop(1);

                // With oldProductIdentifier the mode is set on the product (SubscriptionProductReplacementParams);
                // without it, on the whole purchase as before
                choice.oldProductId = optString(L, -1, "oldProductIdentifier");

                L.getField(-1, "prorationMode");
                if(L.type(-1) == LuaType.STRING) {
                    String modeName = L.toString(-1);
                    if (choice.oldProductId != null) {
                        if (productReplacementMode.containsKey(modeName)) {
                            choice.replacementModeName = modeName;
                        } else {
                            Log.e("Corona", "Error Invalid prorationMode type: " + modeName);
                        }
                    } else if (prorationMode.containsKey(modeName)) {
                        subscriptionUpdateBuilder.setSubscriptionReplacementMode((int) prorationMode.get(modeName));
                    } else {
                        Log.e("Corona", "Error Invalid prorationMode type: " + modeName);
                    }
                }
                L.pop(1);

                L.getField(-1, "productType");
                if(L.type(-1) == LuaType.STRING) {
                    if(L.toString(-1).equals("subs") || L.toString(-1).equals("inapp")){
                        productIdType = L.toString(-1);
                    } else {
                        Log.e("Corona", "Error Invalid productIdType type: " + L.toString(-1));
                    }
                }
                L.pop(1);
            }
            L.pop(1);
        }

        final String f_previousSubscriptionPurchaseToken = previousSubscriptionPurchaseToken;

        ProductDetails productDetails = fCachedProductDetails.get(productId);
        if (productDetails != null) {
            launchPurchase(productDetails, choice, purchaseParams, subscriptionUpdateBuilder, f_previousSubscriptionPurchaseToken != null);
        } else {
            // Product details not cached, need to query first
            List<QueryProductDetailsParams.Product> myProductList = new ArrayList<>();
            QueryProductDetailsParams.Product myProduct = QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(productId)
                    .setProductType(productIdType)
                    .build();
            myProductList.add(myProduct);
            QueryProductDetailsParams detailsParams = QueryProductDetailsParams.newBuilder()
                    .setProductList(myProductList)
                    .build();

            fBillingClient.queryProductDetailsAsync(detailsParams, new ProductDetailsResponseListener() {
                @Override
                public void onProductDetailsResponse(final BillingResult billingResult, QueryProductDetailsResult queryProductDetailsResult) {
                    if (billingResult.getResponseCode() != BillingResponseCode.OK) {
                        Log.e("Corona", "Error while purchasing: " + billingResult.getDebugMessage());
                        fDispatcher.send(new StoreTransactionRuntimeTask(null, billingResult, fListener));
                        return;
                    }
                    List<ProductDetails> list = queryProductDetailsResult.getProductDetailsList();
                    if (list != null) {
                        for (ProductDetails details : list) {
                            fCachedProductDetails.put(details.getProductId(), details);
                            if (details.getProductId().equals(productId)) {
                                launchPurchase(details, choice, purchaseParams, subscriptionUpdateBuilder, f_previousSubscriptionPurchaseToken != null);
                                return;
                            }
                        }
                    }
                    sendPurchaseFailed("Product Id was not found: " + productId);
                }
            });
        }

        return 0;
    }

    // Reads an optional string field of the Lua table at tableIndex. Returns null when it is absent or empty
    private static String optString(LuaState L, int tableIndex, String field) {
        String value = null;
        L.getField(tableIndex, field);
        if (L.type(-1) == LuaType.STRING) {
            value = L.toString(-1);
            if (value.isEmpty()) {
                value = null;
            }
        }
        L.pop(1);
        return value;
    }

    // Tells the app a purchase could not be started, so it is not left waiting for a transaction
    private void sendPurchaseFailed(String message) {
        Log.e("Corona", "Error while purchasing: " + message);
        BillingResult result = BillingResult.newBuilder()
                .setResponseCode(BillingResponseCode.ITEM_UNAVAILABLE)
                .setDebugMessage(message)
                .build();
        fDispatcher.send(new StoreTransactionRuntimeTask(null, result, fListener));
    }

    // Starts Play's purchase flow for one product. For a subscription the offer comes from the caller's choice:
    // an offer token, offer ID or offer tag, and otherwise the base plan (never simply the first offer Play lists,
    // which is a discounted offer whenever the player is eligible for one)
    private void launchPurchase(ProductDetails details, PurchaseChoice choice, BillingFlowParams.Builder purchaseParams,
                                BillingFlowParams.SubscriptionUpdateParams.Builder subscriptionUpdateBuilder, boolean isReplacement) {
        BillingFlowParams.ProductDetailsParams.Builder productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(details);

        if (BillingClient.ProductType.SUBS.equals(details.getProductType())) {
            ProductDetails.SubscriptionOfferDetails offer = BillingUtils.chooseOffer(details, choice.basePlanId, choice.offerToken, choice.offerId, choice.offerTag);
            if (offer == null) {
                sendPurchaseFailed("No subscription offer details found for product: " + details.getProductId());
                return;
            }
            productParams.setOfferToken(offer.getOfferToken());

            if (isReplacement && choice.oldProductId != null) {
                BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.Builder replacement =
                        BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.newBuilder()
                                .setOldProductId(choice.oldProductId);
                if (choice.replacementModeName != null) {
                    replacement.setReplacementMode(productReplacementMode.get(choice.replacementModeName));
                }
                productParams.setSubscriptionProductReplacementParams(replacement.build());
            }
        }

        List<BillingFlowParams.ProductDetailsParams> productDetailsParamsList = new ArrayList<>();
        productDetailsParamsList.add(productParams.build());
        purchaseParams.setProductDetailsParamsList(productDetailsParamsList);
        if (isReplacement) {
            purchaseParams.setSubscriptionUpdateParams(subscriptionUpdateBuilder.build());
        }

        CoronaActivity activity = CoronaEnvironment.getCoronaActivity();
        if (activity != null) {
            BillingResult launched = fBillingClient.launchBillingFlow(activity, purchaseParams.build());
            if (launched.getResponseCode() != BillingResponseCode.OK) {
                Log.e("Corona", "launchBillingFlow: " + launched.getResponseCode() + " " + launched.getDebugMessage());
            }
        }
    }

    // Shows Google Play's own message over the app when the player's subscription payment has failed, with a
    // button to fix the payment method. Play decides whether there is anything to show (at most once a day).
    // Lua: showInAppMessages( [listener] ). The listener gets an "inAppMessage" event whose response is
    // "subscriptionStatusUpdated" (with the token: the player fixed the payment, so check the subscription again)
    // or "noActionNeeded"
    private int showInAppMessages(LuaState L) {
        if (!initSuccessful()) {
            Log.w("Corona", "Please call init before trying to show in-app messages.");
            return 0;
        }

        final CoronaActivity activity = CoronaEnvironment.getCoronaActivity();
        if (activity == null) {
            return 0;
        }

        final int listener = CoronaLua.isListener(L, 1, "inAppMessage") ? CoronaLua.newRef(L, 1) : CoronaLua.REFNIL;
        final InAppMessageParams params = InAppMessageParams.newBuilder()
                .addInAppMessageCategoryToShow(InAppMessageParams.InAppMessageCategoryId.TRANSACTIONAL)
                .build();

        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (fBillingClient == null) {
                    return;
                }
                fBillingClient.showInAppMessages(activity, params, new InAppMessageResponseListener() {
                    @Override
                    public void onInAppMessageResponse(InAppMessageResult inAppMessageResult) {
                        fDispatcher.send(new InAppMessageRuntimeTask(inAppMessageResult, listener));
                    }
                });
            }
        });

        return 0;
    }

    private int purchaseSubscription(LuaState L) {
        return purchaseType(L, SUBS);
    }

    private int purchase(LuaState L) {
        return purchaseType(L, INAPP);
    }

    private int consumePurchase(LuaState L) {
        if (!initSuccessful()) {
            Log.w("Corona", "Please call init before trying to consume products.");
            return 0;
        }

        Runnable processPurchases = new Runnable() {
            @Override
            public void run() {
                for (final Purchase purchase : cachePurchases) {
                    if (!fConsumedPurchases.contains(purchase.getPurchaseToken())) {
                        fConsumedPurchases.add(purchase.getPurchaseToken());
                        ConsumeParams params = ConsumeParams.newBuilder()
                                .setPurchaseToken(purchase.getPurchaseToken())
                                .build();
                        fBillingClient.consumeAsync(params, new ConsumeResponseListener() {
                            @Override
                            public void onConsumeResponse(BillingResult billingResult, String ignore) {
                                if (billingResult.getResponseCode() == BillingResponseCode.OK) {
                                    fDispatcher.send(new StoreTransactionRuntimeTask(purchase, "consumed", fListener));
                                } else {
                                    fConsumedPurchases.remove(purchase.getPurchaseToken());
                                    fDispatcher.send(new StoreTransactionRuntimeTask(purchase, billingResult, fListener));
                                }
                            }
                        });
                    } else {
                        Log.i("Corona", "Product already being consumed, skipping it: " + purchase.getOrderId() + ". It is safe to ignore this message");
                    }
                }
            }
        };
        getPurchasesFromTransaction(L, true, processPurchases);

        return 0;
    }

    private int finishTransaction(LuaState L) {
        if (!initSuccessful()) {
            Log.w("Corona", "Please call init before trying to finishTransaction.");
            return 0;
        }

        Runnable processPurchases = new Runnable() {
            @Override
            public void run() {
                for (final Purchase purchase : cachePurchases) {
                    if (!fAcknowledgedPurchases.contains(purchase.getPurchaseToken())) {
                        if (!purchase.isAcknowledged() && purchase.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
                            fAcknowledgedPurchases.add(purchase.getPurchaseToken());
                            AcknowledgePurchaseParams params = AcknowledgePurchaseParams.newBuilder()
                                    .setPurchaseToken(purchase.getPurchaseToken())
                                    .build();
                            fBillingClient.acknowledgePurchase(params, new AcknowledgePurchaseResponseListener() {
                                @Override
                                public void onAcknowledgePurchaseResponse(BillingResult billingResult) {
                                    if (billingResult.getResponseCode() == BillingResponseCode.OK) {
                                        fDispatcher.send(new StoreTransactionRuntimeTask(purchase, "finished", fListener));
                                    } else {
                                        fAcknowledgedPurchases.remove(purchase.getPurchaseToken());
                                        fDispatcher.send(new StoreTransactionRuntimeTask(purchase, billingResult, fListener));
                                    }
                                }
                            });
                        }
                    } else {
                        Log.i("Corona", "Purchase already being finished (acknowledged): " + purchase.getOrderId() + ". It is safe to ignore this message");
                    }
                }
            }
        };
        getPurchasesFromTransaction(L, false, processPurchases);

        return 0;
    }

    private void getPurchasesFromTransaction(LuaState L, final boolean IAPsOnly, final Runnable task) {
        final HashSet<String> productsIds = new HashSet<String>();
        final HashSet<String> tokens = new HashSet<String>();

        if (L.isTable(1)) {
            int tableLength = L.length(1);
            for (int i = 1; i <= tableLength; i++) {
                L.rawGet(1, i);
                if (L.type(-1) == LuaType.STRING) {
                    productsIds.add(L.toString(-1));
                }
                L.pop(1);
            }

            L.getField(1, "transaction");
            if (L.isTable(-1)) {
                L.getField(-1, "token");
                if (L.type(-1) == LuaType.STRING) {
                    tokens.add(L.toString(-1));
                }
                L.pop(1);

                L.getField(-1, "productIdentifier");
                if (L.type(-1) == LuaType.STRING) {
                    productsIds.add(L.toString(-1));
                }
                L.pop(1);
            }
            L.pop(1);

            L.getField(1, "token");
            if (L.type(-1) == LuaType.STRING) {
                tokens.add(L.toString(-1));
            }
            L.pop(1);

            L.getField(1, "productIdentifier");
            if (L.type(-1) == LuaType.STRING) {
                productsIds.add(L.toString(-1));
            }
            L.pop(1);
        } else {
            if (L.type(1) == LuaType.STRING) {
                productsIds.add(L.toString(1));
            }
        }

        final List<Purchase> allPurchases = new ArrayList<Purchase>();
        final BillingUtils.SynchronizedWaiter waiter = new BillingUtils.SynchronizedWaiter();
        int tasks = 0;

        if (!IAPsOnly) {
            tasks++;
            fBillingClient.queryPurchasesAsync(SUBS, new PurchasesResponseListener() {
                @Override
                public void onQueryPurchasesResponse(BillingResult billingResult, List<Purchase> list) {
                    if (list != null) {
                        allPurchases.addAll(list);
                    }
                    waiter.Hit();
                }
            });
        }

        tasks++;
        fBillingClient.queryPurchasesAsync(INAPP, new PurchasesResponseListener() {
            @Override
            public void onQueryPurchasesResponse(BillingResult billingResult, List<Purchase> list) {
                if (list != null) {
                    allPurchases.addAll(list);
                }
                waiter.Hit();
            }
        });

        waiter.Set(tasks, new Runnable() {
            @Override
            public void run() {
                HashSet<Purchase> purchases = new HashSet<Purchase>();
                for (String productsId : productsIds) {
                    for (Purchase purchase : allPurchases) {
                        for (String purchasePID : purchase.getProducts()) {
                            if(productsId.equals(purchasePID)){
                                purchases.add(purchase);
                            }
                        }
                    }
                }
                for (String token : tokens) {
                    for (Purchase purchase : allPurchases) {
                        if (token.equals(purchase.getPurchaseToken())) {
                            purchases.add(purchase);
                        }
                    }
                }

                cachePurchases = purchases;
                task.run();
            }
        });
    }

    // Wrapper classes remain the same
    private class InitWrapper implements NamedJavaFunction {
        @Override
        public String getName() {
            return "init";
        }

        @Override
        public int invoke(LuaState L) {
            return init(L);
        }
    }

    private class LoadProductsWrapper implements NamedJavaFunction {
        @Override
        public String getName() {
            return "loadProducts";
        }

        @Override
        public int invoke(LuaState L) {
            return loadProducts(L);
        }
    }

    private class PurchaseWrapper implements NamedJavaFunction {
        @Override
        public String getName() {
            return "purchase";
        }

        @Override
        public int invoke(LuaState L) {
            return purchase(L);
        }
    }

    private class PurchaseSubscriptionWrapper implements NamedJavaFunction {
        @Override
        public String getName() {
            return "purchaseSubscription";
        }

        @Override
        public int invoke(LuaState L) {
            return purchaseSubscription(L);
        }
    }

    private class ConsumePurchaseWrapper implements NamedJavaFunction {
        @Override
        public String getName() {
            return "consumePurchase";
        }

        @Override
        public int invoke(LuaState L) {
            return consumePurchase(L);
        }
    }

    private class FinishTransactionWrapper implements NamedJavaFunction {
        @Override
        public String getName() {
            return "finishTransaction";
        }

        @Override
        public int invoke(LuaState L) {
            return finishTransaction(L);
        }
    }

    private class ShowInAppMessagesWrapper implements NamedJavaFunction {
        @Override
        public String getName() {
            return "showInAppMessages";
        }

        @Override
        public int invoke(LuaState L) {
            return showInAppMessages(L);
        }
    }

    private class RestoreWrapper implements NamedJavaFunction {
        @Override
        public String getName() {
            return "restore";
        }

        @Override
        public int invoke(LuaState L) {
            return restore(L);
        }
    }
}