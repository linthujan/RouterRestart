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
        theme: ThemeData(colorSchemeSeed: const Color(0xFF1565C0)),
        darkTheme: ThemeData(colorSchemeSeed: const Color(0xFF1565C0), brightness: Brightness.dark),
        home: const Home(),
      );
}

class Home extends StatefulWidget {
  const Home({super.key});

  @override
  State<Home> createState() => _HomeState();
}

class _HomeState extends State<Home> with WidgetsBindingObserver {
  final account = TextEditingController();
  final password = TextEditingController();
  bool loaded = false;
  bool unsupported = false;
  bool saved = false;
  bool editing = false;
  bool restartOnOpen = true;
  bool testing = false;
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
      account.text = data['account'] as String;
      saved = data['saved'] as bool;
      restartOnOpen = data['restartOnOpen'] as bool;
    });
    if (data['countdown'] as bool) startCountdown();
  }

  void startCountdown() {
    setState(() => countdown = 3);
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
    await router.invokeMethod('restart');
  }

  Future<void> confirmRestart() async {
    final yes = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Restart the router?'),
        content: const Text('Your internet will drop for a minute or two.'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(context, false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(context, true), child: const Text('Restart')),
        ],
      ),
    );
    if (yes == true) await restart();
  }

  Future<void> testLogin() async {
    if (password.text.isEmpty) return;
    setState(() {
      testing = true;
      status = '';
    });
    final error = await router.invokeMethod<String>(
        'login', {'account': account.text.trim(), 'password': password.text});
    if (!mounted) return;
    setState(() {
      testing = false;
      if (error == null) {
        saved = true;
        editing = false;
        password.clear();
        status = 'Signed in. Password saved.';
      } else {
        status = error;
      }
    });
  }

  Future<void> add(String method, String manual) async {
    cancelCountdown();
    final prompted = await router.invokeMethod<bool>(method);
    if (prompted != true && mounted) {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(manual)));
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    timer?.cancel();
    account.dispose();
    password.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Router Restart'),
        actions: [
          if (saved)
            IconButton(
              icon: Icon(editing ? Icons.close : Icons.key),
              tooltip: 'Change password',
              onPressed: () {
                cancelCountdown();
                setState(() => editing = !editing);
              },
            ),
        ],
      ),
      body: unsupported
          ? const Center(child: Text('This app works on Android only. Run it on your phone.'))
          : !loaded
          ? const Center(child: CircularProgressIndicator())
          : ListView(
              padding: const EdgeInsets.all(24),
              children: saved && !editing ? mainView() : setupView(),
            ),
    );
  }

  List<Widget> setupView() => [
        const Text('Enter the same sign-in you use on the router web page.'),
        const SizedBox(height: 16),
        TextField(controller: account, decoration: const InputDecoration(labelText: 'Account')),
        TextField(
          controller: password,
          obscureText: true,
          decoration: const InputDecoration(labelText: 'Password'),
          onSubmitted: (_) => testLogin(),
        ),
        const SizedBox(height: 24),
        FilledButton(
          onPressed: testing ? null : testLogin,
          child: Text(testing ? 'Signing in…' : 'Test login and save'),
        ),
        const SizedBox(height: 16),
        Text(status, textAlign: TextAlign.center),
      ];

  List<Widget> mainView() => [
        const SizedBox(height: 24),
        Center(
          child: SizedBox.square(
            dimension: 200,
            child: FilledButton(
              style: FilledButton.styleFrom(shape: const CircleBorder()),
              onPressed: restarting ? null : (countdown > 0 ? restart : confirmRestart),
              child: restarting
                  ? const CircularProgressIndicator()
                  : countdown > 0
                      ? Text('$countdown', style: const TextStyle(fontSize: 64))
                      : const Icon(Icons.restart_alt, size: 96, semanticLabel: 'Restart router'),
            ),
          ),
        ),
        const SizedBox(height: 16),
        Text(countdown > 0 ? 'Restarting in $countdown…' : status, textAlign: TextAlign.center),
        if (countdown > 0)
          Center(child: OutlinedButton(onPressed: cancelCountdown, child: const Text('Cancel'))),
        const SizedBox(height: 32),
        SwitchListTile(
          title: const Text('Restart when I tap the app icon'),
          subtitle: const Text('3-second countdown with Cancel'),
          value: restartOnOpen,
          onChanged: (value) {
            cancelCountdown();
            setState(() => restartOnOpen = value);
            router.invokeMethod('setRestartOnOpen', value);
          },
        ),
        ListTile(
          leading: const Icon(Icons.dashboard_customize),
          title: const Text('Add Quick Settings button'),
          onTap: () => add('addTile', 'Swipe down twice, tap the pencil, then drag in "Restart router".'),
        ),
        ListTile(
          leading: const Icon(Icons.widgets),
          title: const Text('Add home screen button'),
          onTap: () => add('addWidget', 'Long-press the home screen, open Widgets, pick Router Restart.'),
        ),
      ];
}
