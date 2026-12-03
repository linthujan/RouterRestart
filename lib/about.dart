import 'package:flutter/material.dart';

import 'main.dart';

Future<void> showAboutSheet(BuildContext context) => showModalBottomSheet<void>(
  context: context,
  showDragHandle: true,
  isScrollControlled: true,
  builder: (context) => const AboutSheet(),
);

/// Version, updates, the developer and the project links.
class AboutSheet extends StatefulWidget {
  const AboutSheet({super.key});

  @override
  State<AboutSheet> createState() => _AboutSheetState();
}

// The keys match the fixed addresses on the Android side.
const _social = [
  ('github', Icons.code, 'GitHub'),
  ('linkedin', Icons.work_outline, 'LinkedIn'),
  ('instagram', Icons.photo_camera_outlined, 'Instagram'),
];

const _project = [
  ('source', Icons.folder_open_outlined, 'Source code'),
  ('router', Icons.add_circle_outline, 'Request router support'),
  ('problem', Icons.bug_report_outlined, 'Report a problem'),
];

class _AboutSheetState extends State<AboutSheet> {
  // Null while the check is running.
  Map<String, dynamic>? update;

  @override
  void initState() {
    super.initState();
    checkUpdate();
  }

  Future<void> checkUpdate() async {
    setState(() => update = null);
    final found = await router.invokeMapMethod<String, dynamic>('checkUpdate');
    if (mounted) setState(() => update = found ?? const {});
  }

  Widget updateTile() {
    final latest = update?['latest'] as String?;
    if (latest != null) {
      return ListTile(
        leading: const Icon(Icons.system_update_outlined),
        title: Text('Version $latest is available'),
        trailing: FilledButton(
          onPressed: () => router.invokeMethod('update'),
          child: const Text('Update'),
        ),
      );
    }
    return ListTile(
      leading: const Icon(Icons.system_update_outlined),
      title: Text(
        update == null
            ? 'Checking for updates…'
            : update!['reached'] == true
            ? "You're up to date"
            : "Couldn't check for updates",
      ),
      subtitle: const Text('Tap to check again'),
      onTap: update == null ? null : checkUpdate,
    );
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final installed = update?['installed'] as String?;
    return SafeArea(
      child: SingleChildScrollView(
        padding: const EdgeInsets.fromLTRB(20, 0, 20, 20),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const AppLogo(size: 72),
            const SizedBox(height: 12),
            Text('Router Restart', style: theme.textTheme.titleLarge),
            Text(
              installed == null ? '' : 'Version $installed',
              style: theme.textTheme.bodySmall,
            ),
            const SizedBox(height: 12),
            Card(child: updateTile()),
            const SizedBox(height: 16),
            Text('Developed by Linthujan', style: theme.textTheme.titleSmall),
            const SizedBox(height: 8),
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceEvenly,
              children: [
                for (final (key, icon, label) in _social)
                  Column(
                    children: [
                      IconButton.filledTonal(
                        tooltip: label,
                        icon: Icon(icon),
                        onPressed: () => router.invokeMethod('openLink', key),
                      ),
                      Text(label, style: theme.textTheme.labelSmall),
                    ],
                  ),
              ],
            ),
            const SizedBox(height: 16),
            Card(
              child: Column(
                children: [
                  for (final (key, icon, title) in _project)
                    ListTile(
                      leading: Icon(icon),
                      title: Text(title),
                      trailing: const Icon(Icons.open_in_new, size: 18),
                      onTap: () => router.invokeMethod('openLink', key),
                    ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
