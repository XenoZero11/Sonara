import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/providers.dart';
import '../../../core/supabase/supabase_gateways.dart';
import '../../auth/presentation/auth_providers.dart';
import '../data/supabase_playlist_repository.dart';
import '../data/supabase_track_repository.dart';
import '../domain/playlist_repository.dart';
import '../domain/track_repository.dart';

final trackRepositoryProvider = Provider<TrackRepository>((ref) {
  final client = ref.watch(supabaseClientProvider);
  return SupabaseTrackRepository(
    remote: SupabaseTrackRemoteDataSource(client),
    storage: SupabaseStorageGateway(client),
    currentUserId: () =>
        ref.read(sessionControllerProvider.notifier).currentUserId,
  );
});

final playlistRepositoryProvider = Provider<PlaylistRepository>((ref) {
  final client = ref.watch(supabaseClientProvider);
  return SupabasePlaylistRepository(
    remote: SupabasePlaylistRemoteDataSource(client),
    storage: SupabaseStorageGateway(client),
    currentUserId: () =>
        ref.read(sessionControllerProvider.notifier).currentUserId,
  );
});
