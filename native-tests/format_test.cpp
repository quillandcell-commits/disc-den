// Phase 2 acceptance: disc formats + SAF-style virtual paths + multi-disc swap.
//
// Every game path below lives under "/saf/7/..." which does NOT exist on disk:
// the core can only reach those files through our libretro VFS -> VfsProvider,
// exactly like on Android (where the provider hands out SAF file descriptors).
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>

#include <cstdio>
#include <memory>
#include <string>

#include "libretro_core.h"
#include "selftest.h"
#include "vfs.h"

static int failures = 0;
#define CHECK(cond, ...)                                                    \
    do {                                                                    \
        if (cond) { printf("  PASS  " __VA_ARGS__); printf("\n"); }         \
        else { printf("  FAIL  " __VA_ARGS__); printf("   [%s]\n", #cond); ++failures; } \
    } while (0)

// Maps "/saf/7/<rel>" -> "<root>/<rel>", like SafVfs does with a document tree.
class FakeSaf : public ps1::VfsProvider {
public:
    explicit FakeSaf(std::string root) : root_(std::move(root)) {}
    std::string real(const std::string& v) const {
        const std::string pre = "/saf/7/";
        return v.rfind(pre, 0) == 0 ? root_ + "/" + v.substr(pre.size()) : std::string();
    }
    int openFd(const std::string& v, bool write) override {
        if (write) return -1;   // the user's game folders are read-only to us
        std::string r = real(v);
        return r.empty() ? -1 : ::open(r.c_str(), O_RDONLY | O_CLOEXEC);
    }
    bool stat(const std::string& v, int64_t* size, bool* isDir) override {
        struct ::stat st{};
        std::string r = real(v);
        if (r.empty() || ::stat(r.c_str(), &st) != 0) return false;
        *size = st.st_size;
        *isDir = S_ISDIR(st.st_mode);
        return true;
    }
private:
    std::string root_;
};

// 15-bit PS1 colour through RGB565 loses a little precision (0xFF green -> 0xFA)
static bool near(uint32_t a, uint32_t b) {
    for (int sh = 0; sh <= 16; sh += 8) {
        int d = int((a >> sh) & 0xFF) - int((b >> sh) & 0xFF);
        if (d < -8 || d > 8) return false;
    }
    return true;
}

struct Shot { unsigned w = 0, h = 0; uint32_t corner = 0, center = 0; size_t frames = 0; };

static Shot boot(const std::string& core, const std::string& work, const std::string& game,
                 unsigned discToSwapTo = 0, unsigned* discCount = nullptr) {
    Shot s;
    ps1::LibretroCore c;
    c.setSystemDirectory(work);
    c.setSaveDirectory(work);
    c.setOption("pcsx_rearmed_bios", "HLE");
    c.setVideoSink([&](const void* d, unsigned w, unsigned h, size_t pitch, ps1::PixelFormat f) {
        if (!d) return;
        s.frames++;
        s.w = w; s.h = h;
        auto* base = static_cast<const uint8_t*>(d);
        s.center = ps1::pixelToRgb(base + pitch * (h / 2), w / 2, int(f));
        s.corner = ps1::pixelToRgb(base + pitch * 8, 8, int(f));
    });
    std::string err;
    if (!c.open(core, &err) || !c.loadGame(game, &err)) {
        printf("    (load error: %s)\n", err.c_str());
        return s;
    }
    if (discCount) *discCount = c.discCount();
    if (discToSwapTo) {
        c.swapDisc(discToSwapTo);
        c.reset();            // reboot with the new disc in the tray
    }
    for (int i = 0; i < 240; ++i) c.runFrame();   // HLE CD boot takes a moment
    c.close();
    return s;
}

int main(int argc, char** argv) {
    if (argc < 4) { fprintf(stderr, "usage: format_test <core.so> <discs_dir> <workdir>\n"); return 2; }
    std::string core = argv[1], discs = argv[2], work = argv[3];
    ps1::setVfsProvider(std::make_shared<FakeSaf>(discs), "/saf/");
    const std::string v = "/saf/7/";

    ps1::resetVfsStats();
    Shot cue = boot(core, work, v + "Test Game (Disc 1).cue");
    auto st = ps1::vfsStats();
    printf("cue: %ux%u corner=#%06X centre=#%06X  vfs virtual=%d posix=%d failed=%d\n",
           cue.w, cue.h, cue.corner, cue.center, st.virtualOpens, st.posixOpens, st.failedOpens);
    CHECK(near(cue.corner, 0xFF0000) && near(cue.center, 0x0000FF), ".cue/.bin boots from a virtual SAF path");
    CHECK(st.virtualOpens >= 2, ".cue AND its .bin were opened through the provider (%d)", st.virtualOpens);

    ps1::resetVfsStats();
    Shot chd = boot(core, work, v + "Test Game (Disc 1).chd");
    st = ps1::vfsStats();
    CHECK(near(chd.corner, 0xFF0000) && near(chd.center, 0x0000FF), ".chd boots through libchdr + VFS (#%06X/#%06X)", chd.corner, chd.center);
    CHECK(st.virtualOpens >= 1, ".chd opened through the provider (%d)", st.virtualOpens);

    unsigned count = 0;
    Shot m3u1 = boot(core, work, v + "Test Game.m3u", 0, &count);
    CHECK(count == 2, ".m3u exposes 2 discs (%u)", count);
    CHECK(near(m3u1.corner, 0xFF0000), ".m3u boots disc 1 (#%06X)", m3u1.corner);

    Shot m3u2 = boot(core, work, v + "Test Game.m3u", 1);
    CHECK(near(m3u2.corner, 0x00FF00) && near(m3u2.center, 0xFFFF00), "disc swap to disc 2 + reset boots disc 2 (#%06X/#%06X)", m3u2.corner, m3u2.center);

    ps1::resetVfsStats();
    Shot missing = boot(core, work, v + "Nope.cue");
    CHECK(missing.frames == 0, "missing file fails cleanly");

    printf(failures ? "\n%d FAILED\n" : "\nALL PASSED\n", failures);
    return failures ? 1 : 0;
}
