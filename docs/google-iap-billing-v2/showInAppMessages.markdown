# store.showInAppMessages()

> --------------------- ------------------------------------------------------------------------------------------
> __Type__              [Function][api.type.Function]
> __Return value__      none
> __Revision__          [REVISION_LABEL](REVISION_URL)
> __Keywords__          Google, IAP, in-app purchases, subscriptions, in-app messages
> __See also__          [store.init()][plugin.google-iap-billing-v2.init]
>						[store.*][plugin.google-iap-billing-v2]
> --------------------- ------------------------------------------------------------------------------------------


## Overview

Shows Google Play's own message over the app when the user's subscription payment has failed, with a button to fix the payment method. Google Play decides whether there is anything to show, and shows a message at most once a day. See Google's [documentation](https://developer.android.com/google/play/billing/subscriptions#in-app-messaging).

Call it after [store.init()][plugin.google-iap-billing-v2.init] has completed, for example each time the app starts.


## Syntax

	store.showInAppMessages( [listener] )

##### listener ~^(optional)^~
_[Listener][api.type.Listener]._ Receives an `inAppMessage` event with these properties:

* `response` &mdash; A [string][api.type.String]: `"subscriptionStatusUpdated"` when the user fixed the payment (check the subscription again, for example with [store.restore()][plugin.google-iap-billing-v2.restore]), or `"noActionNeeded"`.

* `token` &mdash; The purchase token ([string][api.type.String]) of the subscription concerned, when `response` is `"subscriptionStatusUpdated"`.


## Example

``````lua
local function onInAppMessage( event )
	if ( event.response == "subscriptionStatusUpdated" ) then
		store.restore()
	end
end

store.showInAppMessages( onInAppMessage )
``````
