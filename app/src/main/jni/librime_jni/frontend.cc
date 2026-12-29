#include "frontend.h"

#include <rime/context.h>
#include <rime/service.h>

using namespace rime;

size_t rime_get_highlighted_candidate_index(RimeSessionId session_id) {
  an<Session> session(Service::instance().GetSession(session_id));
  if (!session) return 0;
  Context* ctx = session->context();
  if (!ctx || !ctx->HasMenu()) return 0;
  auto& seg(ctx->composition().back());
  return seg.selected_index;
}

// These helpers are called only on the Rime dispatcher. Offsets are bytes.
// Keep selected segments (and therefore the user's partial word) intact.
size_t qq_confirmed_length(RimeSessionId id) {
  an<Session> s(Service::instance().GetSession(id));
  if (!s || !s->context()) return 0;
  return s->context()->composition().GetConfirmedPosition();
}

bool qq_replace_pending(RimeSessionId id, const char* expected,
                        const char* replacement) {
  an<Session> s(Service::instance().GetSession(id));
  if (!s || !s->context() || !expected || !replacement) return false;
  Context* ctx = s->context();
  const auto from = ctx->composition().GetConfirmedPosition();
  const auto& raw = ctx->input();
  const std::string next(replacement);
  if (from > raw.size() || raw.substr(from) != expected || next.empty() ||
      next.size() + from > 256 ||
      next.find_first_not_of("23456789abcdefghijklmnopqrstuvwxyz'") != std::string::npos)
    return false;
  ctx->set_input(raw.substr(0, from) + next);
  return true;
}
