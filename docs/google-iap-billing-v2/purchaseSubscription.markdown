
# store.purchaseSubscription()

> --------------------- ------------------------------------------------------------------------------------------
> __Type__              [Function][api.type.Function]
> __Return value__      none
> __Revision__          [REVISION_LABEL](REVISION_URL)
> __Keywords__          Google, IAP, in-app purchases, purchase
> __See also__          [store.init()][plugin.google-iap-billing-v2.init]
>						[store.*][plugin.google-iap-billing-v2]
> --------------------- ------------------------------------------------------------------------------------------


## Overview

Initiates a purchase transaction on a provided product by sending out a purchase request to the store, then dispatches a [storeTransaction][plugin.google-iap-billing-v2.event.storeTransaction] event to the listener defined in [store.init()][plugin.google-iap-billing-v2.init].


## Gotchas

This call does not work for subscription purchases.


## Syntax

	store.purchaseSubscription( productIdentifier [, options] )

##### productIdentifier ~^(required)^~
_[String][api.type.String]._ String representing the product identifier of the item to purchase.

##### options ~^(optional)^~
_[Table][api.type.Table]._ A table that specifies additional parameters of the purchase API call.

## Options Reference

The `options` table contains details about the purchase request.

##### accountId ~^(optional)^~
_[String][api.type.String]._ Specifies an optional string that is uniquely associated with the user's account in your app. This value would be obfuscated (SHA-256 hash) before sending to Google. For more details see [documentation](https://developer.android.com/reference/com/android/billingclient/api/BillingFlowParams.Builder#setObfuscatedAccountId%28java.lang.String%29).

##### obfuscatedAccountId ~^(optional)^~
_[String][api.type.String]._ Specifies an optional obfuscated string that is uniquely associated with the user's account in your app. If set, `accountId` would be ignored. For more details see [documentation](https://developer.android.com/reference/com/android/billingclient/api/BillingFlowParams.Builder#setObfuscatedAccountId%28java.lang.String%29).


##### profileId ~^(optional)^~
_[String][api.type.String]._ Specifies an optional string that is uniquely associated with the user's profile in your app. This value would be obfuscated (SHA-256 hash) before sending to Google. For more details see [documentation](https://developer.android.com/reference/com/android/billingclient/api/BillingFlowParams.Builder#setObfuscatedProfileId%28java.lang.String%29).

##### obfuscatedProfileId ~^(optional)^~
_[String][api.type.String]._ Specifies an optional obfuscated string that is uniquely associated with the user's profile in your app. If set, `profileId` would be ignored. For more details see [documentation](https://developer.android.com/reference/com/android/billingclient/api/BillingFlowParams.Builder#setObfuscatedProfileId%28java.lang.String%29)).

##### offerTag ~^(optional)^~
_[String][api.type.String]._ Buys the first discounted offer of the subscription that carries this tag (set in the Play Console), for example `"intro"`. Google Play only lists the offers a user is eligible for, so if the user cannot have the offer, the base plan is bought at its regular price.

##### offerId ~^(optional)^~
_[String][api.type.String]._ Buys the offer with this ID. Takes precedence over `offerTag`.

##### offerToken ~^(optional)^~
_[String][api.type.String]._ Buys the exact offer with this token, as listed in the `offers` array of the [productList][plugin.google-iap-billing-v2.event.productList] event. Takes precedence over `offerId` and `offerTag`.

##### basePlanId ~^(optional)^~
_[String][api.type.String]._ Limits the choice to offers of this base plan. Useful when a subscription has more than one base plan.

If none of `offerToken`, `offerId` or `offerTag` is given, or the offer named is not available to the user, the base plan is bought. Earlier versions always bought the first offer listed by Google Play, which is a discounted offer whenever the user is eligible for one.

##### subscriptionUpdate ~^(optional)^~
_[Table][api.type.Table]._ Params used to upgrade or downgrade a subscription. See the `subscriptionUpdate` reference in [store.purchase()][plugin.google-iap-billing-v2.purchase].


## Example

``````lua
-- Buy the offer tagged "intro" if the user is eligible for it, otherwise the base plan
store.purchaseSubscription( "com.example.monthly", { offerTag = "intro" } )
``````
