# Basket Planner

An Android app that works out the cheapest way to buy a list of Magic cards on Cardmarket, counting postage to the UK, VAT and the trustee fee, and shows which combinations of sellers cover your list.

Unofficial, and not connected with Cardmarket.

## Install

Open the latest release on your phone, download `basket-planner.apk` and open it. Later versions install over the top and keep your saved lists, so there is no need to uninstall first. If you do uninstall, tick "Keep app data", or use **Save a backup** at the bottom of the Sellers tab.

## Use

1. On the Cardmarket tab, sign in.
2. Open one of your wants lists. Its cards are copied to the planner. (You can also type or paste cards on the List tab.)
3. Tap the blue number beside a seller, then **Next page** until it says the seller is done. **Start from Z** and **Check missing** cover lists too long for Cardmarket to show whole. **Back to page …** returns to where you were in the list after looking a card up. Sellers open in their own tabs, so your list keeps its place. Hold a link to open it behind.
   Set condition, language and foil on the **Rules** tab first and seller pages only load listings that fit, which means fewer pages. **Check missing** gives each card its own price limit, twice its usual cost unless you change it under Rules. **Any price** lifts it for one card, and **Limit to £…** on a seller's page puts one limit on the whole list.
4. Run Cardmarket's shopping wizard on the same list and open its results, to compare them with your plan and add its sellers to the mix.
   Wizard results and your basket also show what each seller really charges for postage, which can be well under Cardmarket's public rates. The planner remembers it.
5. Under **Cards worth checking** on the Compare tab, open your dearest cards. Each card's page lists small and private sellers too.
6. Go back to the Planner tab for the best split.
7. Tap **Start buying**. Each seller's page opens with the copies to buy highlighted. You add each card yourself, and the app ticks it off and offers the next seller. Open your basket at the end to check nothing is missing. **Cheaper options** then suggests cards that would cost less from another seller you have looked at, counting postage and VAT on both parcels.

The app only reads pages you open yourself, and never adds anything to your basket. Your lists are kept on the phone. Card names are sent to [Scryfall](https://scryfall.com), without quantities or anything about you, to look up what each card usually costs on Cardmarket.

## How it is put together

- `app/src/main/assets/index.html`: the planner, including the postage table (read from Cardmarket's calculator on 23 Dec 2026)
- `MainActivity.java`: the two tabs and the step that passes seller pages to the planner
- `.github/workflows/build-apk.yml`: builds the APK and makes a release on every push to `main`

`app/debug.keystore` is a test signing key kept here so updates install over each other. It is public, so only install APKs from this repository's releases, and use a private key if you ever publish to a store.
