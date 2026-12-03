import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:router_restart/main.dart';

Map<String, Object> profile(String id, String name, String host) => {
  'id': id,
  'name': name,
  'host': host,
  'account': 'admin',
  'saved': true,
  'restartOnOpen': true,
};

void main() {
  final calls = <MethodCall>[];
  List<String> methods() => [for (final call in calls) call.method];

  void mock(WidgetTester tester, {bool saved = true, bool countdown = false, bool needsSignIn = true, bool supported = true, Map<String, Object?>? connected, String? latest}) {
    calls.clear();
    // A phone-sized screen, tall enough to show the whole page.
    tester.view.physicalSize = const Size(1080, 3000);
    tester.view.devicePixelRatio = 3;
    addTearDown(tester.view.reset);
    var activeId = 'a';
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(router, (
      MethodCall call,
    ) async {
      calls.add(call);
      if (call.method == 'select') activeId = call.arguments as String;
      if (call.method == 'connected') return connected;
      if (call.method == 'checkUpdate') return {'installed': '1.0.0', 'latest': latest, 'reached': true};
      if (call.method == 'detect') return {'host': '10.0.0.1', 'model': 'Found router', 'ssid': '', 'needsSignIn': needsSignIn, 'supported': supported};
      if (call.method != 'load') return null;
      return {
        'profiles':
            saved
                ? [
                  profile('a', 'Home', '192.168.100.1'),
                  profile('b', 'Office', '192.168.1.1'),
                ]
                : <Object>[],
        'activeId': saved ? activeId : null,
        'countdown': countdown,
      };
    });
  }

  testWidgets('explains itself where there is no Android side', (tester) async {
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      router,
      (call) async => throw MissingPluginException(),
    );
    await tester.pumpWidget(const App());
    await tester.pumpAndSettle();
    expect(find.textContaining('Android only'), findsOneWidget);
  });

  testWidgets('shows the profile of the connected router', (tester) async {
    mock(tester, connected: {'host': '192.168.1.1', 'model': '4G MIFI', 'supported': true, 'profileId': 'b'});
    await tester.pumpWidget(const App());
    await tester.pumpAndSettle();
    expect(find.text('Office'), findsOneWidget);
  });

  testWidgets('an unsupported connected router stops the countdown', (tester) async {
    mock(tester, countdown: true, connected: {'host': '192.168.1.1', 'model': 'HG8245H5', 'supported': false, 'profileId': null});
    await tester.pumpWidget(const App());
    await tester.pumpAndSettle();
    await tester.pump(const Duration(seconds: 7));
    expect(find.textContaining("isn't supported yet"), findsOneWidget);
    expect(methods(), isNot(contains('restart')));
  });

  testWidgets('a newer release can be installed with one tap', (tester) async {
    mock(tester, latest: '1.2.0');
    await tester.pumpWidget(const App());
    await tester.pumpAndSettle();
    await tester.tap(find.text('Update'));
    expect(methods(), contains('update'));
  });

  testWidgets('About shows the developer and links', (tester) async {
    mock(tester);
    await tester.pumpWidget(const App());
    await tester.pumpAndSettle();
    expect(find.textContaining('Linthujan'), findsNothing);
    await tester.tap(find.text('About'));
    await tester.pumpAndSettle();
    expect(find.text('Developed by Linthujan'), findsOneWidget);
    await tester.tap(find.text('Source code'));
    expect(calls.last.method, 'openLink');
    expect(calls.last.arguments, 'source');
  });

  testWidgets('first run shows setup and never restarts', (tester) async {
    mock(tester, saved: false);
    await tester.pumpWidget(const App());
    await tester.pumpAndSettle();
    expect(find.text('Test login and save'), findsOneWidget);
    expect(find.text('IP address (optional)'), findsOneWidget);
    expect(methods(), containsAllInOrder(['load', 'askWifiName', 'detect']));
    expect(methods(), isNot(contains('restart')));
    expect(find.text('10.0.0.1'), findsOneWidget);
    expect(find.text('Found router'), findsOneWidget);
  });

  testWidgets('icon tap restarts the active router after 5 seconds', (
    tester,
  ) async {
    mock(tester, countdown: true);
    await tester.pumpWidget(const App());
    await tester.pump();
    await tester.pump(const Duration(seconds: 4));
    expect(methods(), isNot(contains('restart')));
    await tester.pump(const Duration(seconds: 1));
    expect(calls.where((c) => c.method == 'restart').map((c) => c.arguments), [
      'a',
    ]);
  });

  testWidgets('Cancel stops the countdown', (tester) async {
    mock(tester, countdown: true);
    await tester.pumpWidget(const App());
    await tester.pump();
    await tester.tap(find.text('Cancel'));
    await tester.pump(const Duration(seconds: 7));
    expect(methods(), isNot(contains('restart')));
  });

  testWidgets('switching router changes which one is restarted', (
    tester,
  ) async {
    mock(tester);
    await tester.pumpWidget(const App());
    await tester.pumpAndSettle();
    await tester.tap(find.text('Home'));
    await tester.pumpAndSettle();
    await tester.tap(find.textContaining('Office'));
    await tester.pumpAndSettle();
    await tester.tap(find.byIcon(Icons.restart_alt));
    await tester.pumpAndSettle();
    expect(find.text('Restart Office?'), findsOneWidget);
    await tester.tap(find.text('Restart'));
    await tester.pump();
    expect(calls.last.method, 'restart');
    expect(calls.last.arguments, 'b');
  });

  testWidgets('a model without sign-in asks for no password', (tester) async {
    mock(tester, saved: false, needsSignIn: false);
    await tester.pumpWidget(const App());
    await tester.pumpAndSettle();
    expect(find.text('Password'), findsNothing);
    await tester.tap(find.text('Save router'));
    await tester.pump();
    expect(methods(), contains('save'));
  });

  testWidgets('typing another address asks for a sign-in again', (tester) async {
    mock(tester, saved: false, needsSignIn: false);
    await tester.pumpWidget(const App());
    await tester.pumpAndSettle();
    await tester.enterText(find.widgetWithText(TextField, 'IP address (optional)'), '10.0.0.2');
    await tester.pump();
    expect(find.text('Password'), findsOneWidget);
  });

  testWidgets('an unknown model shows its name and offers its web page', (tester) async {
    mock(tester, saved: false, supported: false);
    await tester.pumpWidget(const App());
    await tester.pumpAndSettle();
    expect(find.textContaining("Found router isn't supported yet"), findsOneWidget);
    expect(find.text('Password'), findsNothing);
    expect(find.text('Test login and save'), findsNothing);
    await tester.tap(find.text('Open router page'));
    expect(calls.last.method, 'openPage');
    expect(calls.last.arguments, '10.0.0.1');
  });

  testWidgets('Add router opens an empty form', (tester) async {
    mock(tester);
    await tester.pumpWidget(const App());
    await tester.pumpAndSettle();
    await tester.tap(find.text('Home'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Add router'));
    await tester.pumpAndSettle();
    expect(find.text('Test login and save'), findsOneWidget);
    expect(find.text('Delete router'), findsNothing);
  });
}
