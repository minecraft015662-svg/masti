"""Compile and run contract checks against the real SongMatcher source.

This is a source-extracted contract test, not an Android/integration test: network
providers and Android models are replaced with tiny value stubs so the exact
SongMatcher Kotlin object can be compiled and exercised without Gradle or SDK.
Requires kotlinc and java on PATH.
"""
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "app/src/main/java/com/legacy/music/HybridSearch.kt"
KOTLINC = shutil.which("kotlinc")
JAVA = shutil.which("java")
if not KOTLINC or not JAVA:
    raise SystemExit("Kotlin contract test requires kotlinc and java on PATH")

src = SOURCE.read_text()
start = src.index("object SongMatcher {")
brace = src.index("{", start)
depth = 0
end = None
for index in range(brace, len(src)):
    if src[index] == "{":
        depth += 1
    elif src[index] == "}":
        depth -= 1
        if depth == 0:
            end = index + 1
            break
if end is None:
    raise SystemExit("Could not extract SongMatcher object from HybridSearch.kt")
matcher = src[start:end]

harness = r'''
import java.util.Locale

data class SongMetadata(
    val id: String, val title: String, val artist: String, val album: String = "",
    val durationMs: Long = 0, val catalogOrder: Int = 0,
)
data class Track(
    val title: String, val artist: String, val album: String = "", val duration: Int = 0,
    val versionLabel: String = "Unverified", val plays: Long = 0,
    val providerArtistNames: List<String> = emptyList(), val isrc: String = "",
    val coverOriginalSongTitle: String = "", val coverOriginalArtist: String = "",
)
''' + matcher + r'''
fun main() {
    var passed = 0
    fun check(name: String, condition: Boolean) {
        check(condition) { "FAIL: $name" }
        println("PASS: $name")
        passed++
    }
    val pal = SongMetadata("1", "Pal Pal Dil Ke Paas", "Arijit Singh", "Pal Pal Dil Ke Paas", 320000)
    check("Pal Pal title match is ranked", SongMatcher.metadataScore("Pal Pal", pal) > 0)
    check("duplicate title tokens are not reduced to one Pal", SongMatcher.metadataScore("Pal Pal", SongMetadata("2", "Pal Jal", "Random Uploader")) == 0)
    check("artist words complete Pal Pal Arijit Singh", SongMatcher.metadataScore("Pal Pal Arijit Singh", pal) > 0)
    check("unrelated metadata is not rescued by artist text", SongMatcher.metadataScore("Pal Pal Arijit Singh", SongMetadata("3", "Jal Jal", "Arijit Singh")) == 0)
    check("295 plus Sidhu Moose Wala matches metadata", SongMatcher.metadataScore("295 Sidhu Moose Wala", SongMetadata("4", "295", "Sidhu Moose Wala")) > 0)
    check("common Heeriye spelling variant is tolerated", SongMatcher.metadataScore("Hiriye Arijit Singh", SongMetadata("5", "Heeriye", "Arijit Singh")) > 0)
    check("long duration mismatch rejects recording candidate", SongMatcher.score(pal, Track("Pal Pal Dil Ke Paas", "Unknown uploader", duration=58)) == 0)
    check("cover is ranked below unverified title candidate", SongMatcher.score(pal, Track("Pal Pal Dil Ke Paas", "Uploader", duration=320, versionLabel="Cover")) < SongMatcher.score(pal, Track("Pal Pal Dil Ke Paas", "Uploader", duration=320)))
    check("uploader alone never verifies singer identity", !SongMatcher.hasVerifiedArtistIdentity(pal, Track("Pal Pal Dil Ke Paas", "Arijit Singh", album="Pal Pal Dil Ke Paas", duration=320, isrc="INABC1234567")))
    check("DDEX credited artist, ISRC, exact album and duration can verify identity", SongMatcher.hasVerifiedArtistIdentity(pal, Track("Pal Pal Dil Ke Paas", "Uploader", album="Pal Pal Dil Ke Paas", duration=320, providerArtistNames=listOf("Arijit Singh"), isrc="INABC1234567")))
    check("missing album metadata cannot be promoted to Exact Match", !SongMatcher.hasVerifiedArtistIdentity(pal, Track("Pal Pal Dil Ke Paas", "Uploader", duration=320, providerArtistNames=listOf("Arijit Singh"), isrc="INABC1234567")))
    check("album mismatch cannot be promoted to Exact Match", !SongMatcher.hasVerifiedArtistIdentity(pal, Track("Pal Pal Dil Ke Paas", "Uploader", album="Different Album", duration=320, providerArtistNames=listOf("Arijit Singh"), isrc="INABC1234567")))
    check("cover-original metadata prevents Original classification", !SongMatcher.hasVerifiedArtistIdentity(pal, Track("Pal Pal Dil Ke Paas", "Uploader", album="Pal Pal Dil Ke Paas", duration=320, providerArtistNames=listOf("Arijit Singh"), isrc="INABC1234567", coverOriginalSongTitle="Pal Pal Dil Ke Paas")))
    check("multi-artist metadata matches a formal credited performer", SongMatcher.hasVerifiedArtistIdentity(SongMetadata("13", "Heeriye", "Jasleen Royal, Arijit Singh", "Heeriye", 194000), Track("Heeriye", "Uploader", album="Heeriye", duration=194, providerArtistNames=listOf("Jasleen Royal", "Arijit Singh"), isrc="INABC1234567")))
    check("title-only fallback does not match partial unrelated phrase", SongMatcher.scoreQueryTitle("Pal Pal", "Pal Jal") == 0)
    check("title-only fallback matches correct repeated phrase", SongMatcher.scoreQueryTitle("Pal Pal", "Pal Pal Dil Ke Paas") > 0)
    check("295 exact title is found without an uploader match", SongMatcher.metadataScore("295", SongMetadata("6", "295", "Sidhu Moose Wala")) > 0)
    check("Brown Munde title and AP Dhillon artist match", SongMatcher.metadataScore("Brown Munde AP Dhillon", SongMetadata("7", "Brown Munde", "AP Dhillon, Gurinder Gill, Shinda Kahlon")) > 0)
    check("Kesariya title and Arijit artist match", SongMatcher.metadataScore("Kesariya Arijit Singh", SongMetadata("8", "Kesariya", "Arijit Singh, Shashwat Singh")) > 0)
    check("Heeriye title and Jasleen Royal artist match", SongMatcher.metadataScore("Heeriye Jasleen Royal", SongMetadata("9", "Heeriye", "Jasleen Royal, Arijit Singh")) > 0)
    check("Excuses title and AP Dhillon artist match", SongMatcher.metadataScore("Excuses AP Dhillon", SongMetadata("10", "Excuses", "AP Dhillon")) > 0)
    check("Perfect title and Ed Sheeran artist match", SongMatcher.metadataScore("Perfect Ed Sheeran", SongMetadata("11", "Perfect", "Ed Sheeran")) > 0)
    check("unrelated title is not accepted despite similar artist words", SongMatcher.metadataScore("Brown Munde AP Dhillon", SongMetadata("12", "Brown Sugar", "AP Dhillon")) == 0)
    println("$passed/23 SongMatcher contract checks passed")
}
'''

with tempfile.TemporaryDirectory(prefix="nova-songmatcher-") as tmp:
    tmp_path = Path(tmp)
    kotlin_file = tmp_path / "SongMatcherContract.kt"
    jar_file = tmp_path / "SongMatcherContract.jar"
    kotlin_file.write_text(harness)
    subprocess.run([KOTLINC, str(kotlin_file), "-include-runtime", "-d", str(jar_file)], check=True)
    subprocess.run([JAVA, "-jar", str(jar_file)], check=True)
