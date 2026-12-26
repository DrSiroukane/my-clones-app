# My Clones

Keeps several logins of the same website side by side on an Android phone (Android 10 or newer; written for Galaxy S24+). Each copy opens full screen from the grid and has its own login. Everything stays inside this one app: nothing else is installed, and uninstalling My Clones removes every copy with it.

No ads, no tracking. The only permission is internet access.

## Install
Download [MyClones.apk](https://github.com/DrSiroukane/my-clones-app/raw/main/MyClones.apk) on the phone and open it. A newer version installs over the old one, and the copies stay.

## Good to know
- Google's "Continue with Google" button doesn't work inside other apps. Sign in with an email address instead.
- For an email sign-in link, touch and hold the button in the email, copy the link, and paste it into the copy. The share menu's "Open in a copy" does the same.
- Copies show the website, so there are no notifications.
- Logins aren't included in backups or moved to a new phone.
- There is room for 30 copies.

## How it works
Android's web view keeps one login per process. The app declares 30 separate processes (`Slots.java` and the manifest), and `SpaceActivity` points each one at the folder of its own copy before any page loads. If that fails, the copy doesn't open, so logins can't mix.

## Build
On Ubuntu 24.04, install the packages listed in `build.sh` and download [bundletool](https://github.com/google/bundletool/releases). Then:

```
BUNDLETOOL=/path/to/bundletool-all.jar KEYSTORE=/path/to/release.jks KEYSTORE_PASSWORD=... ./build.sh
```

The signing key is not in this repository. An app signed with a different key can't update an installed My Clones.

`test` checks the rules that don't need a phone. It needs a real `org.json` (Ubuntu's `libandroid-json-org-java`) on the class path, ahead of `android.jar`.

## Versions before 2.0
They copied whole apps and installed each copy separately. That code is in the history, up to commit f195225.
