/* The HUD add-on's depends line in NEMESIS's own verdict (native/ini.c + native/meta.c, the steps of pkg.c as AutoPlay's NemesisDeps.c has them): a menu older than 3.9.3 refuses the
 * install or update (23, before the zip is extracted: nothing on the car is touched, the installed HUD stays); no menu = as before.
 * usage: HudMenuFloor <our NEMESIS.data> */
#define main autoplay_main
#include "NemesisDeps.c"
#undef main

int main(int argc, char **argv) {
    static char text[65536];
    static const char *menus[] = {"", "3.7.3", "3.8.1", "3.9.0", "3.9.1", "3.9.2", "3.9.3", "3.9.4", "3.10.0", "4.0.0"};
    static const int want[] = {0, 23, 23, 23, 23, 23, 0, 0, 0, 0};
    char why[512], what[160], spec[64];
    pkg_meta hud, step;
    size_t i;
    if (argc < 2 || read_file(argv[1], text, sizeof(text)) < 0) return 2;
    if (parse_meta(text, &hud)) { printf("FAIL  NEMESIS.data does not parse\n"); return 1; }
    eq("the line refuses the menu up to 3.9.2", 1, meta_conflict_spec(hud.depends, "jmk-map-menu", spec, sizeof(spec)) != NULL && !strcmp(spec, "<=3.9.2"), spec);
    for (i = 0; i < sizeof(want) / sizeof(want[0]); i++) {
        inst c[] = {{"usb-handler", "1.17.1", ""}, {"jmk-autoplay", "2.0.4", ""}, {"jmk-autoplay-hud", "0.8.4", "jmk-autoplay@>=1.4.4"}, {"jmk-map-menu", menus[i], ""}, {NULL}};
        if (!menus[i][0]) c[3].id = NULL;
        car = c;
        snprintf(what, sizeof(what), "update 0.8.4 -> this, %s%s", menus[i][0] ? "the menu " : "no menu", menus[i]);
        eq(what, want[i], install(&hud, why, sizeof(why)), why);
    }
    { inst c[] = {{"usb-handler", "1.17.1", ""}, {"jmk-autoplay", "2.0.4", ""}, {"jmk-map-menu", "3.9.3", ""}, {"jmk-autoplay-hud", hud.pkg_ver, hud.depends}, {NULL}};
      inst n = {"jmk-map-menu", "3.9.4", ""}, o = {"jmk-map-menu", "3.9.2", ""};
      car = c;
      meta_of(&n, &step); eq("this HUD installed: the menu's next update goes in", 0, install(&step, why, sizeof(why)), why);
      meta_of(&o, &step); eq("this HUD installed: the menu back to 3.9.2 is refused", 23, install(&step, why, sizeof(why)), why);
      eq("this HUD installed: the menu can still be removed", 0, uninstall("jmk-map-menu", why, sizeof(why)), why); }
    /* the AutoPlay floor (HUD 1.0.4, set h57): below 2.0.4 the depends check itself refuses (22), and AutoPlay goes up first while the HUD of 0.8.4 stays */
    { static const char *aps[] = {"", "1.4.4", "1.4.5", "2.0.0", "2.0.1", "2.0.2", "2.0.3", "2.0.4", "2.0.10", "2.1.0"};
      static const int wa[] = {22, 22, 22, 22, 22, 22, 22, 0, 0, 0};
      for (i = 0; i < sizeof(wa) / sizeof(wa[0]); i++) {
        inst c[] = {{"usb-handler", "1.17.1", ""}, {"jmk-map-menu", "3.9.4", ""}, {"jmk-autoplay", aps[i], ""}, {NULL}};
        if (!aps[i][0]) c[2].id = NULL;
        car = c;
        snprintf(what, sizeof(what), "this HUD on AutoPlay %s", aps[i][0] ? aps[i] : "(none)");
        eq(what, wa[i], install(&hud, why, sizeof(why)), why);
      } }
    { inst c[] = {{"usb-handler", "1.17.1", ""}, {"jmk-map-menu", "3.9.4", ""}, {"jmk-autoplay", "1.4.5", ""}, {"jmk-autoplay-hud", "0.8.4", "jmk-autoplay@>=1.4.4,usb-handler@>=1.17.1,!jmk-map-menu@<=3.9.2"}, {NULL}};
      inst n = {"jmk-autoplay", "2.0.4", ""};
      car = c;
      meta_of(&n, &step); eq("HUD 0.8.4 installed: AutoPlay 2.0.4 goes in", 0, install(&step, why, sizeof(why)), why); }
    { inst c[] = {{"usb-handler", "1.17.1", ""}, {"jmk-map-menu", "3.9.4", ""}, {"jmk-autoplay", "2.0.4", ""}, {"jmk-autoplay-hud", hud.pkg_ver, hud.depends}, {NULL}};
      inst o = {"jmk-autoplay", "2.0.3", ""};
      car = c;
      meta_of(&o, &step); eq("this HUD installed: AutoPlay back to 2.0.3 is refused (we need it)", 21, install(&step, why, sizeof(why)), why); }
    printf("---- %d passed, %d failed\n", pass, fail);
    return fail ? 1 : 0;
}
