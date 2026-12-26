# My Clones

Makes independent copies of apps on an Android phone (Android 10 or newer; written for Galaxy S24+, Android 17). No ads, no internet permission.

## How a copy is made
1. The app's own install files are read from the phone.
2. Everything Android requires to be unique is renamed: package, content providers, own permissions, account type.
3. The files are signed with a key created on the phone, and Android's normal installer installs them.

Nothing is added to the app and no check is bypassed. Apps that ask not to be cloned (REQUIRE_SECURE_ENV) are refused.

## Web copies
Some apps check with Google Play when you sign in, and a copy of the app can't pass. A web copy opens the app's website instead. Each one is a small app of its own, so Android keeps its login apart from the others. My Clones fills in a template (`web`) with the name, address and numbered icon.

Only web copies can use the internet; My Clones itself still can't. They have no notifications, and Google's sign-in button doesn't work in them.

## Sign-in links
Android ties each web link to one installed app. For an app with copies, My Clones can install a tiny link helper that answers the same links and passes them back to My Clones, which opens them in the right copy. With usage access it looks at which app was used last; otherwise it uses the copy last opened from the grid, or asks.

## Install
Download [MyClones.apk](https://github.com/DrSiroukane/my-clones-app/raw/main/MyClones.apk) on the phone and open it. A newer version installs over the old one, and the copies stay.

Uninstalling My Clones deletes the key that signs the copies. Existing copies keep working but can't be updated.

## Build
On Ubuntu 24.04, install the packages listed in `build.sh` and download [bundletool](https://github.com/google/bundletool/releases). Then:

```
BUNDLETOOL=/path/to/bundletool-all.jar KEYSTORE=/path/to/release.jks KEYSTORE_PASSWORD=... ./build.sh
```

The signing key is not in this repository. An app signed with a different key can't update an installed My Clones.

## Code
- `src/app/myclones/engine`: the cloning engine, plain Java
- `src/app/myclones/ui`: the phone app
- `link`: the link helper's only screen
- `web`: the web copy template
- `test`: tools that run the engine on a computer and compare a copy with its original

## Version history
Version 2.0 kept all copies inside the app as websites, without app copies. That code is in the history at commit 1d58f13. Version 2.1 brings back app copies.
