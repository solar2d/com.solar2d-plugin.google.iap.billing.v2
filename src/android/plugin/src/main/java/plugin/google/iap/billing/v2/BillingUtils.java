package plugin.google.iap.billing.v2;

import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.ProductDetails;
import com.ansca.corona.CoronaEnvironment;
import com.naef.jnlua.LuaState;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

public class BillingUtils {
    public static class SynchronizedWaiter {
        private boolean isSet = false;
        private int tasks = 0;
        private Runnable exec;

        public void Set(int tasks, Runnable exec) {
            if (!isSet) {
                this.tasks += tasks;
                this.exec = exec;
                isSet = true;
                checkAndRun();
            }
        }

        public synchronized void Hit() {
            tasks--;
            checkAndRun();
        }

        private void checkAndRun() {
            if (this.tasks == 0 && exec != null) {
                exec.run();
                exec = null;
            }
        }
    }


    public static int normalizeIndex(LuaState L, int tableIndex) {
        if (tableIndex < 0) {
            tableIndex = L.getTop() + tableIndex + 1;
        }
        return tableIndex;
    }
    // The base plan of a subscription: the offer Play lists with no offer ID. With basePlanId, that base plan;
    // otherwise the first one listed. Returns null when the product has no offers at all
    public static ProductDetails.SubscriptionOfferDetails findBasePlan(ProductDetails details, String basePlanId) {
        List<ProductDetails.SubscriptionOfferDetails> offers = details.getSubscriptionOfferDetails();
        if (offers == null || offers.isEmpty()) {
            return null;
        }
        for (ProductDetails.SubscriptionOfferDetails offer : offers) {
            if (offer.getOfferId() == null && (basePlanId == null || basePlanId.equals(offer.getBasePlanId()))) {
                return offer;
            }
        }
        for (ProductDetails.SubscriptionOfferDetails offer : offers) {
            if (offer.getOfferId() == null) {
                return offer;
            }
        }
        return offers.get(0);
    }

    // The offer to buy. In order: the offer with this token, the offer with this ID, the first discounted offer
    // carrying this tag, and otherwise the base plan. Play only lists offers the player is eligible for, so asking
    // for an offer the player cannot have buys the base plan at full price.
    // With basePlanId, only offers of that base plan are considered
    public static ProductDetails.SubscriptionOfferDetails chooseOffer(ProductDetails details, String basePlanId, String offerToken, String offerId, String offerTag) {
        List<ProductDetails.SubscriptionOfferDetails> offers = details.getSubscriptionOfferDetails();
        if (offers == null || offers.isEmpty()) {
            return null;
        }
        for (ProductDetails.SubscriptionOfferDetails offer : offers) {
            if (basePlanId != null && !basePlanId.equals(offer.getBasePlanId())) {
                continue;
            }
            if (offerToken != null && offerToken.equals(offer.getOfferToken())) {
                return offer;
            }
        }
        for (ProductDetails.SubscriptionOfferDetails offer : offers) {
            if (basePlanId != null && !basePlanId.equals(offer.getBasePlanId())) {
                continue;
            }
            if (offerId != null && offerId.equals(offer.getOfferId())) {
                return offer;
            }
        }
        for (ProductDetails.SubscriptionOfferDetails offer : offers) {
            if (basePlanId != null && !basePlanId.equals(offer.getBasePlanId())) {
                continue;
            }
            if (offerTag != null && offer.getOfferId() != null && offer.getOfferTags() != null && offer.getOfferTags().contains(offerTag)) {
                return offer;
            }
        }
        return findBasePlan(details, basePlanId);
    }

    private static String recurrenceModeName(int mode) {
        switch (mode) {
            case ProductDetails.RecurrenceMode.INFINITE_RECURRING:
                return "infinite";
            case ProductDetails.RecurrenceMode.FINITE_RECURRING:
                return "finite";
            case ProductDetails.RecurrenceMode.NON_RECURRING:
                return "nonRecurring";
            default:
                return "unknown";
        }
    }

    // Pushes every offer of a subscription as the "offers" array of the table at tableIndex. Each entry:
    //   offerToken, basePlanId, offerId (absent for a base plan), isBasePlan, tags = { strings },
    //   pricingPhases = { { localizedPrice, priceAmountMicros, priceCurrencyCode, billingPeriod (ISO 8601, "P1M"),
    //   billingCycleCount, recurrenceMode ("infinite", "finite" or "nonRecurring") }, ... } in the order they bill
    private static void pushOffersToLua(ProductDetails details, LuaState L, int tableIndex) {
        List<ProductDetails.SubscriptionOfferDetails> offers = details.getSubscriptionOfferDetails();
        L.newTable();
        if (offers != null) {
            int offerCount = 1;
            for (ProductDetails.SubscriptionOfferDetails offer : offers) {
                L.newTable();

                L.pushString(offer.getOfferToken());
                L.setField(-2, "offerToken");
                L.pushString(offer.getBasePlanId());
                L.setField(-2, "basePlanId");
                if (offer.getOfferId() != null) {
                    L.pushString(offer.getOfferId());
                    L.setField(-2, "offerId");
                }
                L.pushBoolean(offer.getOfferId() == null);
                L.setField(-2, "isBasePlan");

                L.newTable();
                if (offer.getOfferTags() != null) {
                    int tagCount = 1;
                    for (String tag : offer.getOfferTags()) {
                        L.pushString(tag);
                        L.rawSet(-2, tagCount);
                        tagCount++;
                    }
                }
                L.setField(-2, "tags");

                L.newTable();
                int phaseCount = 1;
                for (ProductDetails.PricingPhase phase : offer.getPricingPhases().getPricingPhaseList()) {
                    L.newTable();
                    L.pushString(phase.getFormattedPrice());
                    L.setField(-2, "localizedPrice");
                    L.pushString(String.valueOf(phase.getPriceAmountMicros()));
                    L.setField(-2, "priceAmountMicros");
                    L.pushString(phase.getPriceCurrencyCode());
                    L.setField(-2, "priceCurrencyCode");
                    L.pushString(phase.getBillingPeriod());
                    L.setField(-2, "billingPeriod");
                    L.pushInteger(phase.getBillingCycleCount());
                    L.setField(-2, "billingCycleCount");
                    L.pushString(recurrenceModeName(phase.getRecurrenceMode()));
                    L.setField(-2, "recurrenceMode");
                    L.rawSet(-2, phaseCount);
                    phaseCount++;
                }
                L.setField(-2, "pricingPhases");

                L.rawSet(-2, offerCount);
                offerCount++;
            }
        }
        L.setField(tableIndex, "offers");
    }

    /*
        ToDo: Double-check data fields. Google Billing documentation does not explain the field very well
    */
    public static String getOriginalJson(ProductDetails details) {

        JSONObject originalJson = new JSONObject();
        try {
            if(BillingClient.ProductType.SUBS.equals(details.getProductType()) || BillingClient.ProductType.INAPP.equals(details.getProductType())){
                originalJson.put("title", details.getTitle());
                originalJson.put("description", details.getDescription());
                originalJson.put("productId", details.getProductId());
                originalJson.put("type", details.getProductType());
                originalJson.put("packageName", CoronaEnvironment.getApplicationContext().getPackageName());
            }

            if(BillingClient.ProductType.SUBS.equals(details.getProductType()))
            {
                // the base plan, not whichever offer Play lists first: the offers are in the "offers" array
                ProductDetails.SubscriptionOfferDetails pricingPlan = findBasePlan(details, null);

                int phaseIndex = 0;
                ProductDetails.PricingPhase firstPricingPhase = pricingPlan.getPricingPhases().getPricingPhaseList().get(phaseIndex);
                originalJson.put("skuDetailsToken", pricingPlan.getOfferToken());


                String trialDays = null; // null for no days?
                if(firstPricingPhase.getPriceAmountMicros() == 0) // free trial is always first
                {
                    originalJson.put("trialDays", firstPricingPhase.getBillingPeriod());
                    phaseIndex++;
                    firstPricingPhase = pricingPlan.getPricingPhases().getPricingPhaseList().get(phaseIndex);
                }
                originalJson.put("introductoryPricePeriod", firstPricingPhase.getBillingPeriod());
                originalJson.put("subscriptionPeriod", firstPricingPhase.getBillingPeriod()); //Same things?
                originalJson.put("introductoryPriceCycles", firstPricingPhase.getBillingCycleCount());
                originalJson.put("introductoryPriceAmountMicros", firstPricingPhase.getPriceAmountMicros());
                originalJson.put("introductoryPrice", firstPricingPhase.getFormattedPrice());

                originalJson.put("localizedPrice", firstPricingPhase.getFormattedPrice());
                originalJson.put("price_amount_micros", firstPricingPhase.getPriceAmountMicros());
                originalJson.put("price_currency_code", firstPricingPhase.getPriceCurrencyCode());
                try {
                    ProductDetails.PricingPhase secondPricingPhase = pricingPlan.getPricingPhases().getPricingPhaseList().get(phaseIndex+1);
                    //Second Price
                    originalJson.put("original_price", secondPricingPhase.getFormattedPrice());
                    originalJson.put("original_price_micros", secondPricingPhase.getPriceAmountMicros());
                } catch ( IndexOutOfBoundsException e ) {
                    //Do nothing for now
                }

            }else if(BillingClient.ProductType.INAPP.equals(details.getProductType())){
                originalJson.put("localizedPrice", details.getOneTimePurchaseOfferDetails().getFormattedPrice());
                originalJson.put("price_amount_micros", details.getOneTimePurchaseOfferDetails().getPriceAmountMicros());
                originalJson.put("price_currency_code", details.getOneTimePurchaseOfferDetails().getPriceCurrencyCode());
            }
        } catch (JSONException e) {
            e.printStackTrace();
        }
        return originalJson.toString();
    }

    public static void PushDetailsToLua(ProductDetails details, LuaState L, int tableIndex) {
        tableIndex = normalizeIndex(L, tableIndex);
        L.pushString(details.getTitle());
        L.setField(tableIndex, "title");
        L.pushString(details.getDescription());
        L.setField(tableIndex, "description");

        if(BillingClient.ProductType.INAPP.equals(details.getProductType())){
            L.pushString(details.getOneTimePurchaseOfferDetails().getPriceCurrencyCode());
            L.setField(tableIndex, "priceCurrencyCode");
            L.pushString(String.valueOf(details.getOneTimePurchaseOfferDetails().getPriceAmountMicros()));
            L.setField(tableIndex, "priceAmountMicros");
            L.pushString(details.getOneTimePurchaseOfferDetails().getFormattedPrice());
            L.setField(tableIndex, "localizedPrice");
            L.pushString(getOriginalJson(details));
            L.setField(tableIndex, "originalJson");
        }else if(BillingClient.ProductType.SUBS.equals(details.getProductType())){

            // the price fields describe the base plan (what purchaseSubscription buys when no offer is named);
            // every offer, with its tags and price phases, is in "offers"
            ProductDetails.SubscriptionOfferDetails pricingPlan = findBasePlan(details, null);

            ProductDetails.PricingPhase pricingPhase = pricingPlan.getPricingPhases().getPricingPhaseList().get(0);
            if(pricingPhase.getPriceAmountMicros() == 0) // check to make sure phase is not free trial
            {pricingPhase = pricingPlan.getPricingPhases().getPricingPhaseList().get(1);}
            L.pushString(pricingPhase.getPriceCurrencyCode());
            L.setField(tableIndex, "priceCurrencyCode");
            L.pushString(String.valueOf(pricingPhase.getPriceAmountMicros()));
            L.setField(tableIndex, "priceAmountMicros");
            L.pushString(pricingPhase.getFormattedPrice());
            L.setField(tableIndex, "localizedPrice");

            L.pushString(getOriginalJson(details));
            L.setField(tableIndex, "originalJson");

            pushOffersToLua(details, L, tableIndex);
        }
        L.pushString(details.getProductId());
        L.setField(tableIndex, "productIdentifier");
        L.pushString(details.getProductType());
        L.setField(tableIndex, "type");


    }
}
