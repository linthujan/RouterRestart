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

  void mock(WidgetTester tester, {bool saved = true, bool countdown = false}) {
    calls.clear();
    var activeId = 'a';
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(router, (
      MethodCall call,
    ) async {
      calls.add(call);
      if (call.method == 'select') activeId = call.arguments as String;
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

  testWidgets('first run shows setup and never restarts', (tester) async {
    mock(tester, saved: false);
    await tester.pumpWidget(const App());
    await tester.pumpAndSettle();
    expect(find.text('Test login and save'), findsOneWidget);
    expect(find.text('IP address (optional)'), findsOneWidget);
    expect(methods(), ['load']);
  });

  testWidgets('icon tap restarts the active router after 3 seconds', (
    tester,
  ) async {
    mock(tester, countdown: true);
    await tester.pumpWidget(const App());
    await tester.pump();
    await tester.pump(const Duration(seconds: 2));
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
    await tester.pump(const Duration(seconds: 5));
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
