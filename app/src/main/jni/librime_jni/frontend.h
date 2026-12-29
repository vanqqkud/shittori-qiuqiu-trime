#pragma once

#include <rime_api.h>

#ifdef __cplusplus
extern "C" {
#endif

size_t rime_get_highlighted_candidate_index(RimeSessionId session_id);
size_t qq_confirmed_length(RimeSessionId session_id);
bool qq_replace_pending(RimeSessionId session_id, const char* expected,
                        const char* replacement);

#ifdef __cplusplus
}
#endif
