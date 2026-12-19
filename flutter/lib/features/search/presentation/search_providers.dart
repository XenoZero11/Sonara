import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'search_controller.dart';

final searchControllerProvider =
    NotifierProvider.autoDispose<SongSearchController, SearchState>(
      SongSearchController.new,
    );
