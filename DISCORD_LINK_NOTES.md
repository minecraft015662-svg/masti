# Discord bot link

What was added
- Public playlists of the Discord bot show in the app (Playlists tab + Home "Top playlists") with a **Discord** label.
- Search shows the bot's own search results (the same list the bot web panel shows) on top, labelled **Discord**.
- Public playlists made in the app show on the bot websites with an **APP** label (done on the bot side, see appbridge.py).

How playback works (important)
- The bot finds songs on YouTube / SoundCloud / Spotify. The app does NOT stream those (the app is built to stream only
  sources it is allowed to: Audius and Jamendo). So bot songs are LISTED in the app, and when you tap one the app looks
  for a licensed copy of the same song in Audius / Jamendo (title must match) and plays that. If there is none, it says so.
- The "playable" rule in AppViewModel.verifiedTrackForPlayback was not changed.

New files: BotConfig.kt (address of the bot), BotApi.kt (calls the bot), BotUi.kt (Discord label + song row).
Edited: AppViewModel.kt, Screens.kt, Ui.kt.

Set up
1. BotConfig.kt -> BASE_URL = the bot website address (default http://play.zenithhost.online:19132, the Nova site port).
   If it is http:// and a new domain, add the domain to res/xml/network_security_config.xml.
2. If the bot has APP_API_KEY in .env, put the same value in BotConfig.API_KEY.
3. Nothing else changes in the app; Config.kt is untouched.
Switch the link off: BASE_URL = "".

Not compiled here (no Android SDK in the sandbox). Build it with your normal GitHub Actions run.
