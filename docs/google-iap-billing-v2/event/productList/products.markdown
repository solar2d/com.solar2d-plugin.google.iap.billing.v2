# event.products

> --------------------- ------------------------------------------------------------------------------------------
> __Type__              [Table][api.type.Table]
> __Event__             [productList][plugin.google-iap-billing-v2.event.productList]
> __Revision__          [REVISION_LABEL](REVISION_URL)
> __Keywords__          Google, IAP, in-app purchases, productList, products
> __See also__			[productList][plugin.google-iap-billing-v2.event.productList]
>						[store.*][plugin.google-iap-billing-v2]
> --------------------- ------------------------------------------------------------------------------------------

## Overview

Lua array ([table][api.type.Table]) where each element is itself a Lua table containing the following product information:

* `productIdentifier` &mdash; A [string][api.type.String] representing the product identifier.

* `title` &mdash; A [string][api.type.String] representing the product title.

* `description` &mdash; A [string][api.type.String] representing the product description.

<!--- * `type` &mdash; "inapp", "subs" -->

* `localizedPrice` &mdash; The product price as a localized currency string, for example `$0.99`.

* `priceAmountMicros` &mdash; Price ([string][api.type.String]) in <nobr>micro-units</nobr>, where 1,000,000 <nobr>micro-units</nobr> equal one unit of the currency.

* `priceCurrencyCode` &mdash; ISO 4217 currency code for the price, for example `"GBP"` if the price is specified in British pounds sterling.

For a subscription, the price fields above describe its base plan (the regular price), and the product also has:

* `offers` &mdash; Lua array ([table][api.type.Table]) of every base plan and offer Google Play lists for this user. Google Play only lists the offers the user is eligible for. Each element is a table with:

	* `offerToken` &mdash; A [string][api.type.String] that identifies the offer for [store.purchaseSubscription()][plugin.google-iap-billing-v2.purchaseSubscription].

	* `basePlanId` &mdash; A [string][api.type.String], the ID of the base plan the offer belongs to.

	* `offerId` &mdash; A [string][api.type.String], the ID of the offer. Absent for a base plan.

	* `isBasePlan` &mdash; [Boolean][api.type.Boolean], `true` for a base plan and `false` for an offer.

	* `tags` &mdash; Lua array of the tags ([strings][api.type.String]) set on the offer and its base plan in the Play Console.

	* `pricingPhases` &mdash; Lua array of the price phases, in the order they are billed. Each has `localizedPrice`, `priceAmountMicros` ([string][api.type.String]), `priceCurrencyCode`, `billingPeriod` (ISO 8601, for example `"P1M"`), `billingCycleCount` ([number][api.type.Number]) and `recurrenceMode` (`"infinite"`, `"finite"` or `"nonRecurring"`).
