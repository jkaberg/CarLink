# Changelog

CarLink's releases, newest first. Versions follow `major.minor.patch`; each one is a release on
[GitHub](https://github.com/jkaberg/CarLink/releases) with its APK. The text under each version
is what the in-app update popup shows.

## [Unreleased]

## [1.5.1] - 2026-12-22
- Android Auto opens straight from CarLink’s connecting screen, without a loading screen in between. Some units show a black screen for about a second instead. Not tried in a car yet.

## [1.5.0] - 2026-12-21
- With several phones paired, CarLink finds the one in the car sooner: if the last used phone doesn’t answer in about 7 s (10 s for Android Auto), it tries the next. Not tested with two phones in a car yet.
- While connecting, all phones show on every screen. Tap the connecting one to cancel, or another to switch.
- A phone only used with a cable says “Cable only”.

## [1.4.0] - 2026-12-19
The first stable release. It also has everything from the test versions 1.1.0 to 1.3.0.

- Android Auto: Picture › Balanced and Light no longer make everything larger and cut off the top and bottom. They look the same size as Best, only less sharp.
- Android Auto opens in a window that looks like CarLink’s own “Connecting to …” screen, so there is one loading screen less.
- BYD, Android Auto: fixed calls that stayed on the phone instead of the car’s speakers.
- BYD: the wheel buttons CarLink handles come back by themselves after the car has been off, with Android Auto too.
- BYD: while a phone is connected wirelessly, the car no longer searches for other Wi-Fi networks, which kept its radio away from the phone for up to 41% of a drive. Settings › Connection › Keep the car’s Wi-Fi quiet while connected; needs the car’s ADB approved.

## [1.3.0] - 2026-12-19
- BYD, Android Auto: Google Maps’ charge on arrival now learns your own car from driving at 60 km/h or more, winter and summer apart. Nothing to set; Reset learned clears it. Not yet proven on a real drive.
- Google Maps now expects higher consumption in cold weather on every BYD model, and always on the Tang.

## [1.2.0] - 2026-12-19
- New pair button beside the cog, on Home and in the floating button’s list. It opens the car’s own Bluetooth screen; on a BYD, “Pair a phone” in Settings does too.
- Much simpler home screen: pick which phone to connect, watch a spinner, and open Settings with the cog. Long-press a phone to manage or forget it.
- The floating button only switches phone now: tap it, then tap another phone. The screen dimmer moved to Settings › Display, “Finish setup” to Settings › Connection.
- A phone that connects over Bluetooth now starts CarPlay or Android Auto in the background, and CarLink comes to the front only once the phone is in. Android Auto on Android 14 and newer still opens CarLink first.
- BYD: the playing song (artist first) and the caller show on the dashboard, for CarPlay and Android Auto (#2). Settings › Car › Song and calls on dashboard.
- BYD: the car’s own call screen no longer covers CarPlay or Android Auto. Settings › Car › Answer calls in CarPlay or Android Auto.
- BYD: Android Auto directions use the car’s navigation volume, as CarPlay does. Settings › Sound › Directions on the car’s navigation volume.
- BYD: the wheel’s answer button opens Siri or Google Assistant when there is no call, and answer and hang-up work for CarPlay and Android Auto calls without learning them first.
- BYD: the car’s own AC bar stays on screen below CarPlay and Android Auto. Settings › Display › Show the car’s AC bar; on by default on a BYD.
- BYD: after every update the car stops CarLink from starting by itself. Home now says so once and opens the car’s own list.
- BYD: Settings › Car says when CarLink has no access to the car (ADB off or not approved).
- BYD, wireless Android Auto: music is sent uncompressed to spare the car’s processor, and CarLink reconnects once with compressed music if it keeps breaking up.
- Wireless CarPlay and Android Auto no longer stutter and drop on a car with a 2.4 GHz Wi-Fi network: CarLink leaves that network while a phone is connected. Settings › Connection › Show advanced › Leave the car’s Wi-Fi while connected; on by default on a BYD with Android 10 and approved ADB.
- BYD, DiLink 3 Tang: Google Maps in Android Auto now plans with the car’s charge, once CarLink has read a charge of 50 % or more. Choosing your model under Settings › Car works at once.
- Changing the car model, Share battery or the charging plugs now reconnects the phone by itself.
- Android Auto connects and reconnects faster: after a screen turn, when the phone’s Bluetooth comes on late, after a dropped session (2 s instead of 10), and on a BYD with wireless.
- Android Auto: less delay when pictures arrive in bursts. Settings › Display › Advanced › Skip to the newest picture turns it off.
- Fixed: Android Auto was cut off at the top and bottom after turning a BYD’s screen with the climate bar kept.
- Android Auto shows one CarLink notification instead of two.
- Performance logging is off by default. To measure a drive, tap the version in About seven times, then turn on Settings › General › Performance logging.

## [1.1.1] - 2026-12-18
- Every build now records performance diagnostics and writes one `PERF session` line per connection, so the 1.1.0 changes can be checked. docs/perf/EVALUATE.md explains each line.

## [1.1.0] - 2026-12-18
- Picture quality on Automatic adjusts itself: after a session the car could not keep up with, the next starts one step lower (60 to 30 frames a second, then a smaller picture), and goes back up after three clean sessions.
- Audio buffers adapt to how often music ran dry, for Android Auto and CarPlay (Audio delay on Normal only).
- Fewer settings. Display, Sound, Connection and Car each lose several switches, and “Safe picture” (Off, Safe, Software decoder) replaces the video codec and decoder rows. What you had set carries over, and older backups still restore.
- Advanced pages hold CarLink size, Layout, Rendering, Driving side and the Car brand.
- Defaults now follow BYD’s own receivers: quick Wi-Fi reconnect for Android Auto, acknowledgements after decoding, a 3 s ping timeout, AAC music over Wi-Fi for Android Auto, and keepalive and re-dialing for CarPlay.
- Wireless CarPlay and Android Auto (Android 10 and newer) keep their Wi-Fi Direct network up for the whole drive, so a reconnect only re-dials over Bluetooth.
- BYD DiLink 3: Android Auto music plays through CarLink instead of the car’s Bluetooth, and the full screen is used. To keep the old way, pick Bluetooth under Settings › Sound. DiLink 5.1 still sends music over Bluetooth.
- BYD: while CarPlay or Android Auto runs, CarLink turns off the phone’s Bluetooth music link to the car (calls stay) and restores it afterwards, so the car’s radio no longer plays alongside. The DiLink 3 cluster no longer shows 10.0 km next to 10 km.
- Android Auto starts a little faster, and wired CarPlay no longer waits for the VPN permission check.
- The floating button now goes all the way to the screen edge, and the Dimmer levels fit their buttons with a larger font (#130, reported by gongloo).
- Back from Settings opened from CarPlay’s or Android Auto’s CarLink tile now goes to CarLink’s Home (#130).
- Wireless Android Auto now says “Bluetooth connection failed” when the phone connected back but the Bluetooth handshake failed (#109).
- Settings › Connection › Show advanced says when Home’s Bluetooth choice makes the “Wireless through the stereo’s Bluetooth module” switch have no effect (#132).
- Fixed: a phone plugged in while the stereo is still starting up, before its screen lock is passed, no longer crashes CarLink (from buckydajunior’s fork).
- Fixed: only an iPhone starts CarPlay over USB; Apple’s USB-C headphone adapter or a keyboard no longer open it. On FYT stereos the iPhone check can no longer crash CarLink (#141, reported by kthejoker20).
- Diagnostics › Share log now ends with CarLink’s own lines from Android’s system log, with names, addresses and identifiers hidden, so a crash leaves a trace.
- A wired iPhone left plugged in across ignition is found again, and one unplugged and replugged during a session connects again by itself (from buckydajunior’s fork).
- Stereos whose system restarts during Wi-Fi Direct (seen on an MT8163 unit) no longer loop: after two restarts in a day, Automatic uses the car hotspot instead. A firmware update lifts the block; Diagnostics offers Try Wi-Fi Direct again.
- Fixed: Android Auto directions with “Separate audio streams” no longer go silent after a Bluetooth call on stereos that stay in call mode (seen on an MT8163 unit).
- On a stereo with its own Bluetooth module, the “wireless isn’t available” screen now names only what is really blocked, for example “Wireless CarPlay isn’t available on this stereo yet” where Android Auto still works (#129), and has a “Use this screen’s Bluetooth” button.
- Shared logs and GitHub reports now include the Bluetooth choice and why the next wireless connection goes the way it does, so you are asked fewer questions.
- Failures say what actually happened: Location, Bluetooth, Wi-Fi, VPN and pairing problems each get their own message and fix, and every failure screen has a Back button.
- Wired iPhone: when Android’s Microphone or Camera access switch is off, Home now says “Microphone access is off” with a button to the privacy settings, instead of the Allow dialog coming back for ever.
- New first-time setup: Hello, what this screen is, which phone you will connect, one permission group, pairing, the first connection and the first picture. Anything skipped becomes one “Finish setup” card on Home. Back on the first step now leaves it and shows it again at the next start.
- A missing microphone or notifications permission no longer blocks Home or a connection, and a cable connection is no longer blocked by missing Bluetooth, Wi-Fi or Location permissions.
- CarLink works out what your phone is from facts (Bluetooth services, USB ids, what it says in a session). Diagnostics has a Detected card listing this device and each phone.
- Updates: an Install manually button opens the downloaded update in Android’s own installer, for stereos that block the automatic install (from 0nezar0’s Changan fork).
- Android Auto now closes a dropped connection at once from the second connection on, so a reconnect no longer finds it still taken (from 0nezar0’s Changan fork).
- The floating switcher is now a small round button you can hold and drag anywhere. It shows the running phone and a status dot (green connected, amber reconnecting, red picture stopped), remembers its spot for CarPlay and Android Auto separately, and fades after 4 seconds.
- The switcher’s panel has this connection, Switch phone, Dimmer, Picture size, Stereo apps and CarLink, then Disconnect. Switch and Disconnect ask first. A second phone plugged in asks “Switch to …?” beside the button.
- Settings › Car › Steering-wheel buttons: a button can be learned as CarLink controls, which opens and closes the switcher’s panel. Wheel buttons also work on stereos that send them as messages (FYT, Microntek, Topway, NWD, Winca, FlyAudio, Eryanet, Joying), over CarPlay too.
- Smaller download: each release also has one APK per processor type (arm64-v8a, armeabi-v7a, x86), and CarLink’s updater picks the matching one.
- New look for Home (“Flow Pro”): a status strip with one question and one main button, a panel that follows the state, and a bottom bar for Bluetooth, Network, Phones, Diagnostics and Settings.
- Settings, setup, Diagnostics and About share the new look, with an icon rail and one-tap buttons for choices with a few options.
- Settings is shorter: 27 rows by default instead of 37. Each category ends in Advanced with a CarPlay | Android Auto tab, and “Show advanced” is gone. Several rows moved to Display, Car, Sound and Connection (#95).
- Settings hides rows that cannot apply, such as Root mode without root or the car hotspot details when the method doesn’t use it.
- “Start with the car” is now “Start when the car turns on”. When ZLink, FYT’s Car Link or a similar app would take the phone first, Settings › Connection names it with a Turn off button.
- The setup is shorter: five steps instead of six.
- Diagnostics shows what needs attention first and has Report on GitHub at the top. An update offer no longer opens over the setup, Settings or Diagnostics.
- Screen changes are a short fade, and none with lite rendering or Remove animations.
- Home shows the path the running connection really uses, and its connected time is right when opened mid-session.
- Home can be driven with a steering-wheel knob or D-pad.
- CarPlay’s waiting screen shows the real Bluetooth state and phones.
- Diagnostics › Share log carries the last day of CarPlay engine logs instead of only the newest 400 lines (from pphan93’s fork).
- The smallest text on a car screen is now 24 sp.
- The Automatic connection method’s description now says what it does: Wi-Fi Direct, or the car hotspot when its details are saved, never Same Wi-Fi.
- Home’s Ready screen without a known phone has an Add a new phone button on stereos with their own Bluetooth module.
- Every failure on Home now offers its fix, Try again and Diagnostics next to the QR code.
- Home’s “Turn on Bluetooth” asks Android to turn it on in one tap instead of opening the settings page.
- BYD: Settings › Car › Share battery with the phone (#115). Apple Maps in CarPlay warns at a low charge and offers chargers, and Google Maps in Android Auto treats the car as electric. Off by default.
- BYD: Settings › Car › Share speed and gear with the phone. CarPlay keeps the map moving in tunnels, and Android Auto gets speed, gear and parking brake. Off by default.
- Steering-wheel buttons can be learned for Left, Right, Up, Down, Select, Back and Home, for CarPlay and Android Auto (#106).
- CarPlay engine updated (DiPlay, 2026-11-29 and 2026-11-30): wireless CarPlay no longer drops after about 50 seconds with its screen hidden, silent music is rebuilt, and a dead wireless link on Android 7 head units ends the session within about 20 seconds instead of freezing (#1229).
- Android Auto over USB, “SSL Encrypt failed: SSL_write” after the phone says “Connected to your vehicle” (#96): the cause is not known yet. The attempt now ends at once so the retry starts sooner.
- Android Auto engine updated (DiAuto): on Android 7 screens the wireless hotspot is no longer reported as running without an address.
- Wireless Android Auto recovers by itself after a drop: it retries on the same path after 10 s, up to four times, before Try again is offered. A drop now says what happened instead of “the wireless link was too weak”.
- New: Settings › Connection › “Always use the stereo’s Bluetooth”, on stereos with their own Bluetooth module. It stops CarLink from dialing the iPhone over Android’s radio, which cannot carry CarPlay.
- Fixed: on a stereo with its own Bluetooth module, Home could stay on “Plug in your phone” after the first Bluetooth check ran before the module was up.
- Home says “Turning on the car hotspot…” while CarLink switches it on, instead of the “car hotspot is off” error.
- With a steering-wheel knob or D-pad, Home’s Phones list returns to the phone you were on after cancelling a Switch or Forget question.
- A learned knob that only turns (Left and Right) now walks CarLink’s own screens item by item (#106).
- The APK is about 0.2 MB smaller.
- The update popup no longer shows “What’s new” twice.

## [1.0.18] - 2026-11-23
- UI polish: the floating ball’s badge and “Extra large” no longer get cut off, long failure screens fit a car screen, Report a problem has more room, and setup no longer shows the plugged-in phone twice.
- Fixed: wireless CarPlay started right after a stop could sit on “Linking over Wi-Fi” for 10 s and fail once. CarLink now asks the iPhone to start CarPlay again after 3 s.
- The floating ball no longer reconnects by itself when a size cannot change live; it offers **Reconnect with the new size**.
- New Lab option, “Calls at phone-call rate”, for CarPlay calls over USB where the other person hears you choppy or robotic.
- The floating switcher has a Custom size in percent for CarPlay and Android Auto, with −10, −5, +5 and +10 steps (#83).
- Joying (QZD) stereos: CarPlay and Android Auto directions and the voice assistant now mix over music instead of muting it.
- Fixed: CarPlay directions over USB sounded like a phone call (#83). If directions go silent on your stereo, turn off Settings › Sound & voice › Show advanced › Clear navigation voice over USB.
- CarPlay’s “Screen width reported to iPhone” (Advanced) has 10 mm steps from 120 to 200 mm (#83).
- Navigation volume goes up to +12 dB (Settings › Sound & voice), with peaks softened instead of clipped (#83).
- Fixed: on a phone, Home’s dial no longer cuts off the connection step, and the delete button next to each phone is larger.
- The head unit’s Back button now goes back inside Android Auto instead of opening the exit menu (#72). Turn it off in Settings › Car › Back button goes back in Android Auto.
- Android Auto’s audio buffer and queue can be set under Settings › Sound & voice › Show advanced (#86).
- FYT and Joying stereos: CarPlay and Android Auto turn dark when the car’s lights come on, with Day and night on Automatic. Driving side starts from the side the stereo reports.
- Joying stereos: the voice key opens Siri or Google Assistant during a session. Pick CarLink when the stereo asks which app to use.
- FYT and Joying stereos: when the car is switched on, CarLink connects the last phone as soon as Bluetooth is back.
- Fixed: steering-wheel media buttons can be learned during Android Auto, including keys the stereo sends as media buttons (#81, thanks @dorsi90).
- Fixed: wireless Android Auto stopped answering the phone after the car’s Bluetooth dropped its listeners until the app was restarted, or waited when the phone was already on the hands-free link.
- Fixed: on a BYD split screen, a wireless Android Auto picture that no longer fits its window is reconnected instead of staying stretched. The picture after returning from another app also recovers properly.
- Fixed: BYD head-up display, cluster guidance and turn card no longer go blank during a merge without a side.
- FYT stereos: an iPhone plugged in while CarLink is open is now found. CarLink takes over the stereo’s audio source and hides FYT’s floating button during a session, so wheel buttons reach CarPlay or Android Auto.
- Joying/QZD stereos: CarLink takes the stereo’s audio source during a session, so the radio stops and wheel buttons reach CarPlay or Android Auto.
- Fixed: wireless CarPlay over the car’s own hotspot stalled at “Picture” on head units whose hotspot has no IPv6 (#93, thanks @0nezar0).
- CarPlay engine updated (DiPlay, 2026-11-22): wireless CarPlay works when one of the screen’s addresses cannot take a connection, plus fixes for music skips.
- Fixed: an iPhone with a custom Bluetooth name could get Android Auto instead of CarPlay (#89, #90). CarLink now asks unless the phone offers Android Auto’s own Bluetooth service.
- Fixed: wireless CarPlay could restart every 10 to 20 s during navigation, and a late close from a replaced video stream no longer ends the session (thanks @buckydajunior).
- New: CarPlay’s Same Wi-Fi can reach the router over a wired network (USB Ethernet) instead of this screen’s Wi-Fi (#87). Settings › Connection, with Same Wi-Fi chosen and Show advanced on.
- Fixed: wireless CarPlay music no longer gets extra silence after a Wi-Fi hiccup, and wireless CarPlay over some car hotspots no longer times out on every attempt.

## [1.0.17] - 2026-11-18
- New: Connection method › Head unit server, a backup for wireless Android Auto when Bluetooth or Wi-Fi Direct fails (#70). Turn on “Start head unit server” in Android Auto’s developer settings first, again after every phone restart.
- New: music turns down while a CarPlay direction speaks. Settings › Sound & voice › Lower music during directions, on by default (#83).
- New: Interface size › Extra large, and all sizes are bigger (#83). On an upright phone or tablet, Android Auto stops at the largest size that keeps its full layout.
- New: Ford in the car brand list (#33).
- With Picture on Automatic, CarPlay uses HEVC where the screen’s decoder handles it, and falls back to H.264 otherwise.
- Report a problem says when the same report was already sent, and offers the update first when a newer CarLink is out.
- Fixed: Android Auto on an upright phone or tablet could be tapped but not dragged at larger sizes.
- Fixed: a phone or tablet set to the BYD brand kept Android Auto’s music on the phone.
- Fixed: a wired Android Auto phone whose USB link blinked ended in “unplug and plug in again”; CarLink now restarts the link itself.
- Fixed: wireless was refused on a stereo whose Bluetooth module started after CarLink, and CarPlay no longer waits for Android Auto’s engine when only iPhones are known (thanks @pphan93).
- Fixed: wireless Android Auto stopped listening for the phone after a Bluetooth error.
- Fixed: a stereo’s wake signal no longer covers a running picture with Home, Autochips quick-boot stereos start CarLink on wake, and the Android Auto exit menu no longer crashes (thanks @0nezar0, #84).
- Security: the CarPlay engine is hardened against malformed data from the phone, and Android Auto’s message parser is updated (CVE-2024-7254, thanks @0nezar0).

## [1.0.16] - 2026-11-12
- New: change the interface size (Small, Medium, Large) live from the floating switcher, in CarPlay and Android Auto on a phone or tablet.
- New: Settings › Screen type (Automatic, Car stereo, Phone or tablet), for when CarPlay shows black bars or the picture turns when it shouldn’t.
- Fixed: head units with a 4G modem or a battery reading were taken for a phone, giving CarPlay a square picture with black bars (#33, #65).
- Fixed: CarPlay and Android Auto look the same size side by side on a phone or tablet, and the floating switcher is no longer oversized.
- New: sharper Android Auto on tablets whose decoder carries it (2560x1440 HEVC).
- New Sound settings: CarPlay audio delay, sound and microphone levels, “Call audio plays as” Media for head units that play calls too quietly, resume music after connecting, and a call audio test in Diagnostics.
- New: setup asks how big CarPlay and Android Auto should look, Home names the step a connection failed on and offers Forget and re-pair, and settings can be backed up and restored.
- New: the floating switcher has quick toggles for night mode, a screen dimmer and the stereo’s launcher.
- Faster: CarPlay and Android Auto restart sooner over USB.
- Fixed: Android Auto over Wi-Fi Direct no longer waits up to 2 minutes when the screen reports “busy” (#40). Wireless CarPlay offers every hotspot address (#42).
- Better bug reports: the scanned report carries a failure summary.
- Settings › About can offer test versions (off by default).

## [1.0.15] - 2026-11-10
- Fixed: on Android 17, Home kept saying “Permissions needed” for wireless CarPlay because Allow never asked for the Local network permission (#38). Wireless Android Auto asks for it too.
- Fixed: on a phone or tablet used as the screen, turning it no longer drops CarPlay to Home for 10-50 s, and Android Auto turns with the screen without reconnecting.
- Fixed: on a phone or tablet used as the screen, Android Auto drew a phone-sized layout with oversized icons; it now looks like a car display.
- CarPlay runs at 60 fps where the hardware carries it, so it lags less behind touches.
- Faster and lighter on low-end head units: less video memory, smaller buffers, and a quicker start. On units with 1.5 GB of memory or less, CarPlay is capped at 1280x720 and the floating switcher starts off.
- Fixed: when this screen cannot set up its Wi-Fi Direct link, Android Auto now says so instead of “your phone didn’t answer” (#40).
- Fixed: a green CarPlay screen on phones such as the Huawei P20 Lite (#26).
- New: CarLink runs on Intel (x86) head units such as FYT/SYU SC9853i stereos (thanks j0hann3sk).
- Fixes from DiPlay: wired CarPlay stalls, a silent call microphone, a lost picture after split screen, and music at the car’s own sample rate.

## [1.0.14] - 2026-11-10
- New: Settings › Connection › Show advanced › “Switch the car hotspot on”. When wireless needs the stereo’s hotspot and it is off, CarLink switches it on (#36). Needs “Modify system settings”; some stereos also need debugging approved.
- Fixed: an iPhone could be sent to Android Auto every time, for example with a custom pairing name. Home now asks when unsure (thanks pphan93).
- Fixed: wireless Android Auto said “Wireless isn’t available on this stereo yet” on some stereos without a real Bluetooth module (thanks pphan93).
- Fixed: CarLink closed with an error when the phone disconnected on some Android 15 tablets (thanks MrKeltron), and a crash on Android 8 when a CarPlay connection ended as it started (thanks j0hann3sk).

## [1.0.13] - 2026-11-07
- Fixed: Android Auto on a rotating screen still showed a portrait picture after turning to landscape. CarLink now reconnects in the new orientation.
- Fixed: wireless CarPlay through a stereo’s Bluetooth module was blocked with “choose an iPhone”.
- Fixed: on stereos that turn Wi-Fi off while their hotspot is on, the car hotspot connection was blocked with “Wi-Fi is off”.
- Wired CarPlay no longer stays on “Getting CarPlay ready” on head units that miss the iPhone reconnecting.
- Android Auto ends a corrupted connection at once instead of after a long freeze.

## [1.0.12] - 2026-11-06
- New (experimental): wireless CarPlay on FYT stereos whose Bluetooth is a separate module. Turn on Settings › “Use the stereo’s Bluetooth module” and disable the stereo’s own “Car Link” app (com.syu.carlink) first. If it doesn’t connect, please share the log from Diagnostics.

## [1.0.11] - 2026-11-06
- Fixed: Android Auto on a rotating screen was stretched and could not be tapped correctly after turning. CarLink now reconnects in the new orientation.
- Fixed: a crash in Android Auto on head units that report no Bluetooth service.

## [1.0.10] - 2026-11-05
- Fixed: CarLink could not be installed (“App not installed”) on a screen that also has the Open Headunit app.
- Stereos without Wi-Fi Direct: CarLink stops retrying it and uses the screen’s hotspot. If the hotspot is off, Home says so right away.
- Stereos with a Bluetooth module CarLink can’t reach: Home says up front that wireless CarPlay isn’t available instead of retrying every 30 seconds.
- Diagnostics: the log shows each start-up and phone Bluetooth signal the screen sends.

## [1.0.9] - 2026-11-04
- Fixed: 1.0.8 closed right after opening on Android 7 head units. If it does not open on your stereo, install this version by hand; your settings are kept.
- Fixed: wireless CarPlay kept retrying several times a second when CarLink was missing a permission.

## [1.0.8] - 2026-11-04
- Stereos with an external Bluetooth module: wireless Android Auto and CarPlay can go through the module, detected automatically. Tap the Bluetooth chip on Home to choose between the module and the screen’s own Bluetooth.
- When an iPhone and an Android phone both try to connect, Home asks which one to use.
- Phone list: a delete icon on each phone (forgets and unpairs it), an “Add a new phone” row, and phones with the same name told apart.
- A failure on Home shows a QR code that opens a ready-filled GitHub issue with details and log.
- Faster starts for wireless connections and re-plugged USB phones, and quicker recovery when a wired iPhone drops and comes back.
- Android Auto on this screen (experimental, Settings › Connection, Show advanced).
- Settings › Connection › Show advanced: offer less charging current over USB if wired CarPlay drops after a few seconds.
- Diagnostics names more problems: another projection or mirroring app, the stereo’s clock, low storage, another VPN, and Unisoc UMS512 chips.
- A phone that is no longer paired no longer blocks every automatic start.

## [1.0.7] - 2026-10-27
- Wireless CarPlay: a stuck start or an iPhone that left is noticed in seconds, and a slow first join is no longer cut off early.
- Turning on Location, Bluetooth or Wi-Fi from quick settings retries a blocked start right away.
- Smoother CarPlay on slow head units.
- Stereos with an external Bluetooth/Wi-Fi module: Home says “plug in your phone” up front.
- iPads and iPods are no longer treated as iPhones.
- Android Auto engine fixes: steadier USB and wireless handshakes, fewer broken frames, better 5 GHz fallback. CarPlay engine updated.
- “Report a problem” names the phone and session, shows a timeline and settings, hides serials and MAC addresses, and can copy the full log.

<!-- more -->

## [1.0.6] - 2026-10-20
- Faster connections: USB Android Auto in about 1.3 s (was 3.2 s), wireless Android Auto in about 3 s.
- Fixed an Android Auto video glitch where the map and app bar broke up for a moment.
- A phone that was already plugged in, or still in an old Android Auto session, connects without unplugging it.
- The USB permission prompt no longer comes back on every plug once “Always” was ticked.
- Setup: “Allow all” goes through every permission, shows the real problem with a one-tap fix, and has “Use another phone”.
- Home asks for a missing Wi-Fi password right there, and offers hotspot settings or Wi-Fi Direct when the car hotspot is off. The hotspot name and password are filled in from the stereo.
- Tapping CarLink’s tile in Android Auto or CarPlay opens CarLink’s Settings; Return goes back.
- A plugged-in phone stays on the cable; CarLink no longer starts wireless for it.
- Slow head units get Direct video output and a lighter CarPlay picture automatically.
- CarPlay shows CarLink’s icon instead of BYD’s on other car brands.
- Root mode for rooted stereos (Settings › Connection, Show advanced): no permission popups, and Wi-Fi low-latency mode while a phone is connected.

## [1.0.5] - 2026-10-20
- USB Android Auto opens its screen again without “display over other apps” (broken since 1.0.3).
- A phone already plugged in when CarLink opened now connects. Unplugging clears its “Allow” or error screen, and plugging in again after Disconnect connects it.
- The VPN “Allow” button for wired CarPlay works.
- Wireless Android Auto 17.8: CarLink completes the hands-free Bluetooth link the phone now requires.
- Steering-wheel buttons: Settings › Car › Steering-wheel buttons lets you press a button and use it for the voice assistant, calls, play/pause, next or previous, in CarPlay and Android Auto.
- Android Auto keeps its full layout with media controls on short screens, and offers a widescreen layout for ultrawide screens.
- After a CarPlay call ends, music and navigation sound come back reliably.
- If Android loses a phone’s pairing, Home says so and opens Bluetooth settings to pair again.
- A warning when the stereo’s own phone link may take the microphone during a call.

## [1.0.4] - 2026-10-19
- CarPlay on iOS 27 with sound but a black screen: CarLink offers “Direct video output” (also in Settings › Display › Advanced) and can turn it on and reconnect in one tap.
- Wireless Android Auto on stereos whose Bluetooth is a separate module (FYT, ZLink and similar), as an experimental option under Settings › Connection › Show advanced.
- CarLink opens when the car’s ignition wakes the stereo, not only after a full reboot.
- Android 17: Android Auto keeps its sound and microphone when it starts while another app is open.
- Engines updated (DiPlay 0.2.21, DiAuto 0.3.12): wired CarPlay retries by itself, music controls respond on time, Wi-Fi Direct is steadier, and exiting Android Auto on the phone no longer reconnects it.

## [1.0.3] - 2026-10-19
- CarLink no longer refuses to connect when “Display over other apps” isn’t allowed; only the floating switcher needs it.
- Motorcycles: Indian two-wheeler makes (Hero, Honda, TVS, Bajaj, Royal Enfield and more) in the brand picker.
- Shared logs and GitHub reports leave out routine screen switches.

## [1.0.2] - 2026-10-15
- Faster and smoother on low-end stereos: stereos with a weak GPU get the lighter look automatically (cold start about 35% faster on a test setup like a Unisoc UIS8581A stereo).
- Quicker first launch, and the Android Auto engine is no longer started in advance on stereos with little memory and no Android phone set up.

## [1.0.1] - 2026-10-15
- Stereos whose Bluetooth is a separate module (common on FYT) are recognised. CarLink says plainly that wireless isn’t available there yet and to use a USB cable, and Diagnostics shows what it found.
- Report on GitHub: one tap in Diagnostics, or on a failed connection, opens a new issue with the error, device details and log lines filled in.
- CarPlay engine updated (DiPlay 0.2.19): H.264 video on stereos without a hardware HEVC decoder, steadier music, clearer Bluetooth errors.
- The CarPlay menu matches CarLink’s light or dark theme and has larger buttons.
- Passwords are removed from shared logs as well as addresses.

## [1.0.0] - 2026-10-10
The first public release of CarLink: CarPlay and Android Auto in one app for Android car stereos, tablets and phones used as the car’s display.

- An iPhone gets CarPlay, an Android phone gets Android Auto; CarLink tells them apart by itself.
- Works over USB and wirelessly. Wireless uses Wi-Fi Direct by default; the car’s hotspot and the same Wi-Fi network are options.
- One Home screen with one status and one action, and a plain-language explanation with a one-tap fix when something is wrong.
- First-time setup for permissions, your car’s brand (BYD adds its DiLink extras) and pairing your phone.
- A floating switcher over CarPlay and Android Auto to change phones or return to CarLink.
- Diagnostics with device checks and a shareable connection log.
- A 16 MB download that starts quickly on low-end stereos, and updates from GitHub Releases that ask before downloading and are checked before installing.

CarPlay is experimental and not Apple-certified: it may stop working after an iOS update.
