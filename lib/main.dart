import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'about.dart';

const router = MethodChannel('router');

/// The blue of the app icon.
const brand = Color(0xFF014BC5);

void main() => runApp(const App());

ThemeData appTheme(Brightness brightness) {
  final colors = ColorScheme.fromSeed(
    seedColor: brand,
    brightness: brightness,
    primary: brightness == Brightness.light ? brand : null,
  );
  final rounded = RoundedRectangleBorder(
    borderRadius: BorderRadius.circular(16),
  );
  return ThemeData(
    colorScheme: colors,
    appBarTheme: const AppBarTheme(centerTitle: true),
    cardTheme: CardThemeData(
      elevation: 0,
      margin: EdgeInsets.zero,
      color: colors.surfaceContainerHigh,
      shape: rounded,
      clipBehavior: Clip.antiAlias,
    ),
    inputDecorationTheme: InputDecorationTheme(
      filled: true,
      fillColor: colors.surfaceContainerHigh,
      border: OutlineInputBorder(
        borderRadius: BorderRadius.circular(14),
        borderSide: BorderSide.none,
      ),
      focusedBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(14),
        borderSide: BorderSide(color: colors.primary, width: 2),
      ),
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        minimumSize: const Size(64, 52),
        shape: rounded,
      ),
    ),
  );
}

/// The app icon's symbol on its blue.
class AppLogo extends StatelessWidget {
  const AppLogo({super.key, required this.size});

  final double size;

  @override
  Widget build(BuildContext context) => Container(
    width: size,
    height: size,
    padding: EdgeInsets.all(size / 7),
    decoration: BoxDecoration(
      color: brand,
      borderRadius: BorderRadius.circular(size / 4),
    ),
    child: Image.asset('assets/logo.png'),
  );
}

class App extends StatelessWidget {
  const App({super.key});

  @override
  Widget build(BuildContext context) => MaterialApp(
    title: 'Router Restart',
    theme: appTheme(Brightness.light),
    darkTheme: appTheme(Brightness.dark),
    home: const Home(),
  );
}

class Home extends StatefulWidget {
  const Home({super.key});

  @override
  State<Home> createState() => _HomeState();
}

class Profile {
  Profile(Map<Object?, Object?> map)
    : id = map['id'] as String,
      name = map['name'] as String,
      host = map['host'] as String,
      account = map['account'] as String,
      saved = map['saved'] as bool,
      noLogin = map['noLogin'] == true,
      model = map['model'] as String? ?? '',
      ssid = map['ssid'] as String? ?? '',
      restartOnOpen = map['restartOnOpen'] as bool;

  final String id;
  final String name;
  final String host;
  final String account;
  final bool saved;
  final bool noLogin;
  final String model;
  final String ssid;
  bool restartOnOpen;

  /// Where this router is: its Wi-Fi when known, and its address.
  String get location => ssid.isEmpty ? host : '$ssid  ·  $host';
}

class _HomeState extends State<Home> with WidgetsBindingObserver {
  final name = TextEditingController();
  final host = TextEditingController();
  final account = TextEditingController();
  final password = TextEditingController();
  List<Profile> profiles = [];
  Profile? active;
  // The profile open in the form; adding is true for a new one.
  Profile? edited;
  bool adding = false;
  bool loaded = false;
  bool unsupported = false;
  bool testing = false;
  bool restarting = false;
  bool showPassword = false;
  // The address whose router model needs no sign-in, if the form knows one.
  String? openHost;
  // A connected router the app can't restart yet, and its model.
  String? unknownHost;
  String unknownModel = '';
  String status = '';
  // The connected router when no profile fits it, and a newer app version.
  Map<String, dynamic>? other;
  String? latest;
  bool hasWidget = false;
  int countdown = 0;
  Timer? timer;

  bool get noLogin => _isFormAddress(openHost);
  bool get unknownRouter => _isFormAddress(unknownHost);
  bool _isFormAddress(String? address) =>
      address != null && (host.text.isEmpty || host.text.trim() == address);

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    router.setMethodCallHandler((call) async {
      if (call.method != 'progress' || !mounted) return;
      setState(() {
        status = call.arguments['text'] as String;
        restarting = !(call.arguments['finished'] as bool);
      });
    });
    start();
  }

  Future<void> start() async {
    await load();
    if (!loaded) return;
    await checkConnected();
    final found = await router.invokeMapMethod<String, dynamic>('checkUpdate');
    if (mounted) setState(() => latest = found?['latest'] as String?);
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      refresh();
    } else if (countdown > 0) {
      // Leaving the app during the countdown must not restart the router.
      cancelCountdown();
    }
  }

  bool get idle =>
      loaded && !adding && edited == null && !restarting && countdown == 0;

  /// After coming back, the phone may be on another Wi-Fi.
  Future<void> refresh() async {
    if (!idle) return;
    await load();
    await checkConnected();
  }

  /// Shows the profile of the connected router, or says why there is none.
  Future<void> checkConnected() async {
    if (!loaded || adding || edited != null || restarting) return;
    final found = await router.invokeMapMethod<String, dynamic>('connected');
    if (!mounted || found == null || adding || edited != null || restarting) {
      return;
    }
    final id = found['profileId'] as String?;
    final unknown = id == null && found['model'] != null;
    setState(() => other = unknown ? found : null);
    // Never count down to a restart while connected to some other router.
    if (unknown) cancelCountdown();
    if (id != null && id != active?.id) {
      cancelCountdown();
      await router.invokeMethod('select', id);
      status = '';
      await load();
    }
  }

  Future<void> load() async {
    final Map<String, dynamic> data;
    try {
      data = (await router.invokeMapMethod<String, dynamic>('load'))!;
    } on MissingPluginException {
      // Web and desktop have no native side.
      if (mounted) setState(() => unsupported = true);
      return;
    }
    if (!mounted) return;
    setState(() {
      loaded = true;
      hasWidget = data['hasWidget'] == true;
      profiles = [
        for (final map in data['profiles'] as List) Profile(map as Map),
      ];
      active = profiles.where((p) => p.id == data['activeId']).firstOrNull;
      // A profile whose password was lost goes straight to its form.
      if (active != null && !active!.saved) {
        fillForm(active);
      } else {
        edited = null;
        adding = profiles.isEmpty;
        if (adding) fillForm(null);
      }
    });
    if (adding) detect();
    if (data['countdown'] as bool) startCountdown();
  }

  void fillForm(Profile? profile) {
    edited = profile;
    adding = profile == null;
    name.text = profile?.name ?? '';
    host.text = profile?.host ?? '';
    account.text = profile?.account ?? 'admin';
    openHost = profile?.noLogin == true ? profile!.host : null;
    unknownHost = null;
    showPassword = false;
    password.clear();
  }

  void openForm(Profile? profile) {
    cancelCountdown();
    setState(() {
      status = '';
      fillForm(profile);
    });
    if (profile == null) detect();
  }

  /// Pre-fills a new profile from the connected router, keeping anything already typed.
  Future<void> detect() async {
    await router.invokeMethod('askWifiName');
    final found = await router.invokeMapMethod<String, dynamic>('detect');
    if (!mounted || !adding || found == null) return;
    final address = found['host'] as String?;
    final model = found['model'] as String?;
    final ssid = found['ssid'] as String? ?? '';
    setState(() {
      if (host.text.isEmpty) host.text = address ?? '';
      if (name.text.isEmpty) name.text = ssid.isNotEmpty ? ssid : model ?? '';
      if (found['needsSignIn'] == false) openHost = address;
      if (found['supported'] == false) {
        unknownHost = address;
        unknownModel = model ?? 'This router';
      }
    });
  }

  void closeForm() => setState(() {
    status = '';
    edited = null;
    adding = false;
  });

  Future<void> select(Profile profile) async {
    cancelCountdown();
    await router.invokeMethod('select', profile.id);
    status = '';
    await load();
  }

  void startCountdown() {
    setState(() => countdown = 5);
    timer = Timer.periodic(const Duration(seconds: 1), (_) {
      setState(() => countdown--);
      if (countdown == 0) restart();
    });
  }

  void cancelCountdown() {
    timer?.cancel();
    if (mounted) setState(() => countdown = 0);
  }

  Future<void> restart() async {
    cancelCountdown();
    setState(() {
      restarting = true;
      status = 'Starting…';
    });
    await router.invokeMethod('restart', active!.id);
  }

  Future<bool> ask(String title, String message, String action) async =>
      await showDialog<bool>(
        context: context,
        builder:
            (context) => AlertDialog(
              title: Text(title),
              content: Text(message),
              actions: [
                TextButton(
                  onPressed: () => Navigator.pop(context, false),
                  child: const Text('Cancel'),
                ),
                FilledButton(
                  onPressed: () => Navigator.pop(context, true),
                  child: Text(action),
                ),
              ],
            ),
      ) ==
      true;

  Future<void> confirmRestart() async {
    final yes = await ask(
      'Restart ${active!.name}?',
      '${active!.location}\nYour internet will drop for a minute or two.',
      'Restart',
    );
    if (yes) await restart();
  }

  Future<void> save() async {
    // The keyboard would otherwise cover the result.
    FocusManager.instance.primaryFocus?.unfocus();
    setState(() {
      testing = true;
      status = '';
    });
    final error = await router.invokeMethod<String>('save', {
      'id': edited?.id,
      'name': name.text.trim(),
      'host': host.text.trim(),
      'account': account.text.trim(),
      'password': password.text,
    });
    if (!mounted) return;
    if (error != null) {
      setState(() {
        testing = false;
        status = error;
      });
      return;
    }
    testing = false;
    status = 'Saved.';
    password.clear();
    other = null;
    await load();
  }

  Future<void> delete(Profile profile) async {
    final yes = await ask(
      'Delete ${profile.name}?',
      'Its address and saved password are removed from this phone.',
      'Delete',
    );
    if (!yes) return;
    await router.invokeMethod('delete', profile.id);
    status = '';
    await load();
  }

  Future<void> add(String method, String manual) async {
    cancelCountdown();
    final prompted = await router.invokeMethod<bool>(method);
    if (prompted != true && mounted) {
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(manual)));
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    timer?.cancel();
    name.dispose();
    host.dispose();
    account.dispose();
    password.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final form = adding || edited != null;
    return Scaffold(
      appBar: AppBar(
        title:
            form || active == null
                ? Text(
                  adding
                      ? 'Add router'
                      : form
                      ? 'Edit router'
                      : 'Router Restart',
                )
                : switcher(),
        actions: [
          if (!form && active != null)
            IconButton(
              icon: const Icon(Icons.edit_outlined),
              tooltip: 'Edit router',
              onPressed: restarting ? null : () => openForm(active),
            ),
          if (form && profiles.isNotEmpty)
            IconButton(
              icon: const Icon(Icons.close),
              tooltip: 'Close',
              onPressed: closeForm,
            ),
        ],
      ),
      body: SafeArea(
        child:
            unsupported
                ? const Center(
                  child: Text(
                    'This app works on Android only. Run it on your phone.',
                  ),
                )
                : !loaded
                ? const Center(child: CircularProgressIndicator())
                : ListView(
                  padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
                  children: [
                    if (latest != null) updateNotice(),
                    ...form ? setupView() : mainView(),
                    const SizedBox(height: 16),
                    aboutButton(),
                  ],
                ),
      ),
    );
  }

  /// The router name in the app bar; tap it to switch or add one.
  Widget switcher() => PopupMenuButton<Profile?>(
    tooltip: 'Switch router',
    enabled: !restarting,
    position: PopupMenuPosition.under,
    onOpened: cancelCountdown,
    itemBuilder:
        (context) => [
          for (final profile in profiles)
            CheckedPopupMenuItem(
              value: profile,
              checked: profile.id == active!.id,
              child: Text('${profile.name}  ·  ${profile.location}'),
            ),
          const PopupMenuDivider(),
          // A null value would count as dismissing the menu, so this item uses onTap.
          PopupMenuItem(
            onTap: () => openForm(null),
            child: const Text('Add router'),
          ),
        ],
    onSelected: (profile) => select(profile!),
    child: Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Flexible(child: Text(active!.name, overflow: TextOverflow.ellipsis)),
        const Icon(Icons.arrow_drop_down),
      ],
    ),
  );

  Widget header(String title, String message) {
    final theme = Theme.of(context);
    return Column(
      children: [
        const AppLogo(size: 88),
        const SizedBox(height: 16),
        Text(
          title,
          textAlign: TextAlign.center,
          style: theme.textTheme.titleLarge,
        ),
        const SizedBox(height: 4),
        Text(
          message,
          textAlign: TextAlign.center,
          style: theme.textTheme.bodyMedium?.copyWith(
            color: theme.colorScheme.onSurfaceVariant,
          ),
        ),
        const SizedBox(height: 24),
      ],
    );
  }

  /// A coloured box for results and errors.
  Widget banner(String text, {bool error = false}) {
    final colors = Theme.of(context).colorScheme;
    final foreground =
        error ? colors.onErrorContainer : colors.onSecondaryContainer;
    return Card(
      color: error ? colors.errorContainer : colors.secondaryContainer,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Row(
          children: [
            Icon(
              error ? Icons.error_outline : Icons.info_outline,
              color: foreground,
            ),
            const SizedBox(width: 12),
            Expanded(child: Text(text, style: TextStyle(color: foreground))),
          ],
        ),
      ),
    );
  }

  List<Widget> setupView() {
    const gap = SizedBox(height: 12);
    return [
      header(
        unknownRouter
            ? 'Not supported yet'
            : edited == null
            ? 'Connect your router'
            : 'Router settings',
        unknownRouter
            ? "$unknownModel isn't supported yet, so the app can't restart it. You can still restart it from its web page."
            : noLogin
            ? 'This router model restarts without a sign-in.'
            : 'Enter the same sign-in you use on the router web page.',
      ),
      TextField(
        controller: name,
        decoration: const InputDecoration(
          labelText: 'Name (optional)',
          hintText: 'Home',
          prefixIcon: Icon(Icons.label_outline),
        ),
      ),
      gap,
      TextField(
        controller: host,
        onChanged: (_) => setState(() {}),
        keyboardType: const TextInputType.numberWithOptions(decimal: true),
        decoration: const InputDecoration(
          labelText: 'IP address (optional)',
          hintText: 'Found from your Wi-Fi',
          prefixIcon: Icon(Icons.lan_outlined),
        ),
      ),
      if (!noLogin && !unknownRouter) ...[
        gap,
        TextField(
          controller: account,
          decoration: const InputDecoration(
            labelText: 'Account',
            prefixIcon: Icon(Icons.person_outline),
          ),
        ),
        gap,
        TextField(
          controller: password,
          obscureText: !showPassword,
          decoration: InputDecoration(
            labelText: 'Password',
            helperText:
                edited?.saved == true && !edited!.noLogin
                    ? 'Leave blank to keep the saved one'
                    : null,
            prefixIcon: const Icon(Icons.lock_outline),
            suffixIcon: IconButton(
              tooltip: showPassword ? 'Hide password' : 'Show password',
              icon: Icon(
                showPassword ? Icons.visibility_off : Icons.visibility,
              ),
              onPressed: () => setState(() => showPassword = !showPassword),
            ),
          ),
          onSubmitted: (_) => save(),
        ),
      ],
      const SizedBox(height: 20),
      if (status.isNotEmpty) ...[banner(status, error: true), gap],
      if (unknownRouter)
        FilledButton.icon(
          onPressed: () => router.invokeMethod('openPage', unknownHost),
          icon: const Icon(Icons.open_in_browser),
          label: const Text('Open router page'),
        )
      else
        FilledButton(
          onPressed: testing ? null : save,
          child: Text(
            testing
                ? 'Checking…'
                : noLogin
                ? 'Save router'
                : 'Test login and save',
          ),
        ),
      if (edited != null) ...[
        gap,
        TextButton.icon(
          style: TextButton.styleFrom(
            foregroundColor: Theme.of(context).colorScheme.error,
          ),
          onPressed: testing ? null : () => delete(edited!),
          icon: const Icon(Icons.delete_outline),
          label: const Text('Delete router'),
        ),
      ],
    ];
  }

  Widget restartButton() {
    final colors = Theme.of(context).colorScheme;
    return Center(
      child: SizedBox.square(
        dimension: 232,
        child: Stack(
          fit: StackFit.expand,
          children: [
            // The ring empties during the countdown and spins while restarting.
            CircularProgressIndicator(
              value:
                  restarting
                      ? null
                      : countdown > 0
                      ? countdown / 5
                      : 1,
              strokeWidth: 8,
              color: countdown > 0 || restarting ? colors.primary : null,
              backgroundColor: colors.primaryContainer,
              valueColor:
                  countdown > 0 || restarting
                      ? null
                      : AlwaysStoppedAnimation(colors.primaryContainer),
            ),
            Padding(
              padding: const EdgeInsets.all(20),
              child: FilledButton(
                style: FilledButton.styleFrom(
                  shape: const CircleBorder(),
                  elevation: 4,
                ),
                onPressed:
                    restarting
                        ? null
                        : (countdown > 0 ? restart : confirmRestart),
                child:
                    countdown > 0
                        ? Text(
                          '$countdown',
                          style: const TextStyle(fontSize: 72),
                        )
                        : const Icon(
                          Icons.restart_alt,
                          size: 96,
                          semanticLabel: 'Restart router',
                        ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget aboutButton() => Center(
    child: TextButton.icon(
      onPressed: () {
        cancelCountdown();
        showAboutSheet(context);
      },
      icon: const Icon(Icons.info_outline),
      label: const Text('About'),
    ),
  );

  /// A card with one thing to do about it.
  Widget notice(IconData icon, String text, String action, VoidCallback onTap) =>
      Padding(
        padding: const EdgeInsets.only(bottom: 12),
        child: Card(
          color: Theme.of(context).colorScheme.secondaryContainer,
          child: ListTile(
            leading: Icon(icon),
            title: Text(text),
            trailing: FilledButton(onPressed: onTap, child: Text(action)),
          ),
        ),
      );

  Widget updateNotice() => notice(
    Icons.system_update_outlined,
    'Version $latest is available',
    'Update',
    () => router.invokeMethod('update'),
  );

  /// The connected router, when it isn't one of the saved ones.
  Widget otherNotice() {
    final model = other!['model'] as String;
    return other!['supported'] == true
        ? notice(
          Icons.router_outlined,
          "Connected to $model, which isn't saved yet",
          'Add',
          () => openForm(null),
        )
        : notice(
          Icons.warning_amber_outlined,
          "Connected to $model, which isn't supported yet",
          'Open page',
          () => router.invokeMethod('openPage', other!['host']),
        );
  }

  List<Widget> mainView() => [
    if (other != null) otherNotice(),
    Card(
      child: ListTile(
        leading: const Icon(Icons.router_outlined),
        title: Text(active!.model.isEmpty ? 'Router' : active!.model),
        subtitle: Text(active!.location),
      ),
    ),
    const SizedBox(height: 28),
    restartButton(),
    const SizedBox(height: 16),
    Text(
      countdown > 0
          ? 'Restarting in $countdown…'
          : restarting
          ? 'Restarting'
          : 'Tap to restart',
      textAlign: TextAlign.center,
      style: Theme.of(context).textTheme.titleMedium,
    ),
    const SizedBox(height: 12),
    if (countdown > 0)
      Center(
        child: OutlinedButton(
          onPressed: cancelCountdown,
          child: const Text('Cancel'),
        ),
      )
    else if (status.isNotEmpty)
      banner(status),
    const SizedBox(height: 24),
    Card(
      child: Column(
        children: [
          SwitchListTile(
            secondary: const Icon(Icons.touch_app_outlined),
            title: const Text('Restart when I tap the app icon'),
            subtitle: const Text('5-second countdown with Cancel'),
            value: active!.restartOnOpen,
            onChanged: (value) {
              cancelCountdown();
              setState(() => active!.restartOnOpen = value);
              router.invokeMethod('setRestartOnOpen', value);
            },
          ),
          const ListTile(
            dense: true,
            title: Text('Shortcuts restart whichever router you are on'),
          ),
          ListTile(
            leading: const Icon(Icons.dashboard_customize_outlined),
            title: const Text('Add Quick Settings button'),
            trailing: const Icon(Icons.chevron_right),
            onTap:
                () => add(
                  'addTile',
                  'Swipe down twice, tap the pencil, then drag in "Restart router".',
                ),
          ),
          ListTile(
            leading: const Icon(Icons.widgets_outlined),
            title: Text(
              hasWidget ? 'Home screen button added' : 'Add home screen button',
            ),
            trailing: Icon(hasWidget ? Icons.check : Icons.chevron_right),
            onTap:
                hasWidget
                    ? null
                    : () => add(
                      'addWidget',
                      'Long-press the home screen, open Widgets, pick Router Restart.',
                    ),
          ),
        ],
      ),
    ),
  ];
}
