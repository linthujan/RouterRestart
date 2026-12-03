import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

const router = MethodChannel('router');

void main() => runApp(const App());

class App extends StatelessWidget {
  const App({super.key});

  @override
  Widget build(BuildContext context) => MaterialApp(
    title: 'Router Restart',
    theme: ThemeData(colorSchemeSeed: const Color(0xFF014BC5)),
    darkTheme: ThemeData(
      colorSchemeSeed: const Color(0xFF014BC5),
      brightness: Brightness.dark,
    ),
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
      restartOnOpen = map['restartOnOpen'] as bool;

  final String id;
  final String name;
  final String host;
  final String account;
  final bool saved;
  final bool noLogin;
  bool restartOnOpen;
}

class _HomeState extends State<Home> with WidgetsBindingObserver {
  final name = TextEditingController();
  final host = TextEditingController();
  final account = TextEditingController();
  final password = TextEditingController();
  List<Profile> profiles = [];
  Profile? active;
  // A connected router the app can't restart yet, and its model.
  String? unknownHost;
  String unknownModel = '';
  bool get unknownRouter =>
      unknownHost != null &&
      (host.text.isEmpty || host.text.trim() == unknownHost);
  // The profile open in the form; adding is true for a new one.
  Profile? edited;
  bool adding = false;
  bool loaded = false;
  bool unsupported = false;
  bool testing = false;
  // The address whose router model needs no sign-in, if the form knows one.
  String? openHost;
  bool get noLogin =>
      openHost != null && (host.text.isEmpty || host.text.trim() == openHost);
  bool restarting = false;
  String status = '';
  int countdown = 0;
  Timer? timer;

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
    load();
  }

  // Leaving the app during the countdown must not restart the router.
  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state != AppLifecycleState.resumed && countdown > 0) cancelCountdown();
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
    password.clear();
    unknownHost = null;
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
    final found = await router.invokeMapMethod<String, dynamic>('detect');
    if (!mounted || !adding || found == null) return;
    setState(() {
      if (host.text.isEmpty) host.text = found['host'] as String? ?? '';
      if (name.text.isEmpty) name.text = found['name'] as String? ?? '';
      if (found['needsSignIn'] == false) openHost = found['host'] as String?;
      if (found['supported'] == false) {
        unknownHost = found['host'] as String?;
        unknownModel = found['name'] as String? ?? 'This router';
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

  Future<void> confirmRestart() async {
    final yes = await showDialog<bool>(
      context: context,
      builder:
          (context) => AlertDialog(
            title: Text('Restart ${active!.name}?'),
            content: Text(
              '${active!.host}\nYour internet will drop for a minute or two.',
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(context, false),
                child: const Text('Cancel'),
              ),
              FilledButton(
                onPressed: () => Navigator.pop(context, true),
                child: const Text('Restart'),
              ),
            ],
          ),
    );
    if (yes == true) await restart();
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
    await load();
  }

  Future<void> delete(Profile profile) async {
    final yes = await showDialog<bool>(
      context: context,
      builder:
          (context) => AlertDialog(
            title: Text('Delete ${profile.name}?'),
            content: const Text(
              'Its address and saved password are removed from this phone.',
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(context, false),
                child: const Text('Cancel'),
              ),
              FilledButton(
                onPressed: () => Navigator.pop(context, true),
                child: const Text('Delete'),
              ),
            ],
          ),
    );
    if (yes != true) return;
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
                ? Text(adding ? 'Add router' : 'Router Restart')
                : switcher(),
        actions: [
          if (!form && active != null)
            IconButton(
              icon: const Icon(Icons.edit),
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
      body:
          unsupported
              ? const Center(
                child: Text(
                  'This app works on Android only. Run it on your phone.',
                ),
              )
              : !loaded
              ? const Center(child: CircularProgressIndicator())
              : ListView(
                padding: const EdgeInsets.all(24),
                children: form ? setupView() : mainView(),
              ),
    );
  }

  /// The router name in the app bar; tap it to switch or add one.
  Widget switcher() => PopupMenuButton<Profile?>(
    tooltip: 'Switch router',
    enabled: !restarting,
    onOpened: cancelCountdown,
    itemBuilder:
        (context) => [
          for (final profile in profiles)
            CheckedPopupMenuItem(
              value: profile,
              checked: profile.id == active!.id,
              child: Text('${profile.name}  ·  ${profile.host}'),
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

  List<Widget> setupView() => [
    Text(
      unknownRouter
          ? "$unknownModel isn't supported yet, so the app can't restart it. You can still restart it from its web page."
          : noLogin
          ? 'This router model restarts without a sign-in.'
          : 'Enter the same sign-in you use on the router web page.',
    ),
    const SizedBox(height: 16),
    TextField(
      controller: name,
      decoration: const InputDecoration(
        labelText: 'Name (optional)',
        hintText: 'Home',
      ),
    ),
    TextField(
      controller: host,
      onChanged: (_) => setState(() {}),
      keyboardType: const TextInputType.numberWithOptions(decimal: true),
      decoration: const InputDecoration(
        labelText: 'IP address (optional)',
        hintText: 'Found from your Wi-Fi',
      ),
    ),
    if (!noLogin && !unknownRouter) ...[
      TextField(
        controller: account,
        decoration: const InputDecoration(labelText: 'Account'),
      ),
      TextField(
        controller: password,
        obscureText: true,
        decoration: InputDecoration(
          labelText: 'Password',
          helperText:
              edited?.saved == true && !edited!.noLogin
                  ? 'Leave blank to keep the saved one'
                  : null,
        ),
        onSubmitted: (_) => save(),
      ),
    ],
    const SizedBox(height: 16),
    if (status.isNotEmpty)
      Padding(
        padding: const EdgeInsets.only(bottom: 16),
        child: Text(
          status,
          textAlign: TextAlign.center,
          style: TextStyle(color: Theme.of(context).colorScheme.error),
        ),
      ),
    if (unknownRouter)
      FilledButton(
        onPressed: () => router.invokeMethod('openPage', unknownHost),
        child: const Text('Open router page'),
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
    if (edited != null)
      TextButton(
        onPressed: testing ? null : () => delete(edited!),
        child: const Text('Delete router'),
      ),
  ];

  List<Widget> mainView() => [
    Text(active!.host, textAlign: TextAlign.center),
    const SizedBox(height: 24),
    Center(
      child: SizedBox.square(
        dimension: 200,
        child: FilledButton(
          style: FilledButton.styleFrom(shape: const CircleBorder()),
          onPressed:
              restarting ? null : (countdown > 0 ? restart : confirmRestart),
          child:
              restarting
                  ? const CircularProgressIndicator()
                  : countdown > 0
                  ? Text('$countdown', style: const TextStyle(fontSize: 64))
                  : const Icon(
                    Icons.restart_alt,
                    size: 96,
                    semanticLabel: 'Restart router',
                  ),
        ),
      ),
    ),
    const SizedBox(height: 16),
    Text(
      countdown > 0 ? 'Restarting in $countdown…' : status,
      textAlign: TextAlign.center,
    ),
    if (countdown > 0)
      Center(
        child: OutlinedButton(
          onPressed: cancelCountdown,
          child: const Text('Cancel'),
        ),
      ),
    const SizedBox(height: 32),
    SwitchListTile(
      title: const Text('Restart when I tap the app icon'),
      subtitle: const Text('5-second countdown with Cancel'),
      value: active!.restartOnOpen,
      onChanged: (value) {
        cancelCountdown();
        setState(() => active!.restartOnOpen = value);
        router.invokeMethod('setRestartOnOpen', value);
      },
    ),
    ListTile(
      leading: const Icon(Icons.dashboard_customize),
      title: const Text('Add Quick Settings button'),
      onTap:
          () => add(
            'addTile',
            'Swipe down twice, tap the pencil, then drag in "Restart router".',
          ),
    ),
    ListTile(
      leading: const Icon(Icons.widgets),
      title: const Text('Add home screen button'),
      onTap:
          () => add(
            'addWidget',
            'Long-press the home screen, open Widgets, pick Router Restart.',
          ),
    ),
  ];
}
