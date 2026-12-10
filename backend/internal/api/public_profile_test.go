package api

import "testing"

func TestPublicProfileContainsOnlyPublicProgression(t *testing.T) {
	s := newTestServer()
	h := s.Handler()
	one, two := register(t, h, "profileviewer"), register(t, h, "profileowner")
	owner := decode[User](t, call(t, h, "GET", "/users/me", two, nil))
	path := "/users/" + owner.ID
	if rr := call(t, h, "GET", path, "", nil); rr.Code != 401 {
		t.Fatalf("unauthenticated %d", rr.Code)
	}
	if rr := call(t, h, "GET", "/users/missing", one, nil); rr.Code != 404 {
		t.Fatalf("missing %d", rr.Code)
	}
	profile := decode[map[string]any](t, call(t, h, "GET", path, one, nil))
	if len(profile) != 6 || profile["character_type"] != "unselected" {
		t.Fatalf("unexpected public fields: %v", profile)
	}
	starter(t, h, two)
	s.characterXP[owner.ID] = 600
	profile = decode[map[string]any](t, call(t, h, "GET", path, one, nil))
	if len(profile) != 6 || profile["character_type"] != "wolf" || profile["character_level"] != float64(2) || profile["username"] != "profileowner" {
		t.Fatalf("unexpected profile: %v", profile)
	}
	for _, field := range []string{"id", "username", "xp", "level", "character_type", "character_level"} {
		if _, ok := profile[field]; !ok {
			t.Fatalf("missing %s", field)
		}
	}
}
