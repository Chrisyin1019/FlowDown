// SPDX-License-Identifier: GPL-3.0-only
#include <jni.h>
#include <aria2/aria2.h>
#include <string>
#include <memory>
#include <cstdint>

extern "C" int flow_plan(int, int64_t, uint32_t);
extern "C" uint32_t flow_map(const uint8_t*, size_t, int);
extern "C" int flow_retry(int, int);

#define METHOD(type, name) extern "C" JNIEXPORT type JNICALL Java_org_flowdown_android_Engine_##name
// All calls run on the same serial executor. Never install process signal handlers.
static aria2::Session* session = nullptr;
static bool ready = false;

static std::string str(JNIEnv* env, jstring input) {
    const char* p = env->GetStringUTFChars(input, nullptr);
    if (!p) return {};
    std::string result(p);
    env->ReleaseStringUTFChars(input, p);
    return result;
}

METHOD(jint, plan)(JNIEnv*, jclass, jint limit, jlong length, jint flags) {
    return flow_plan(limit, length, flags);
}
METHOD(jint, delay)(JNIEnv*, jclass, jint error, jint attempt) {
    return flow_retry(error, attempt);
}

METHOD(jboolean, open)(JNIEnv* env, jclass, jstring trust, jboolean peer, jstring agent) try {
    if (session) return true;
    if (!ready && aria2::libraryInit() != 0) return false;
    ready = true;
    aria2::SessionConfig config;
    config.keepRunning = true;
    config.useSignalHandler = false;
    session = aria2::sessionNew({
        {"no-conf","true"}, {"ca-certificate",str(env,trust)}, {"check-certificate","true"},
        {"max-concurrent-downloads","5"}, {"file-allocation","none"},
        {"auto-save-interval","1"}, {"disk-cache","0"}, {"auto-file-renaming","false"},
        {"allow-overwrite","false"}, {"always-resume","true"}, {"continue","true"},
        {"max-tries","2"}, {"retry-wait","2"}, {"connect-timeout","12"}, {"timeout","25"},
        {"min-split-size","1M"}, {"piece-length","1M"}, {"user-agent",str(env,agent)},
        {"seed-time","0"}, {"enable-dht",peer?"true":"false"}, {"enable-dht6","false"},
        {"dht-file-path",str(env,trust)+".dht"}, {"bt-enable-lpd","false"},
        {"follow-torrent","false"}, {"follow-metalink","false"},
        {"max-download-result","1000"}, {"summary-interval","0"}
    }, config);
    return session != nullptr;
} catch (...) { return false; }

METHOD(jlongArray, add)(JNIEnv* env, jclass, jstring url, jstring dir, jint limit,
                   jstring proxy, jstring validator, jstring pin, jint mode, jboolean ranges) try {
    if (!session) return nullptr;
    std::string count = std::to_string(limit);
    aria2::KeyVals opts = {{"dir",str(env,dir)}, {"split",count},
        {"max-connection-per-server",count}, {"all-proxy",str(env,proxy)}};
    auto check = str(env,validator);
    if (mode == 0) opts.emplace_back("out","payload");
    if (ranges) opts.emplace_back("enable-http-pipelining","true");
    if (!check.empty()) opts.emplace_back("header","If-Range: " + check);
    if (env->GetStringLength(pin)) opts.emplace_back("ssh-host-key-md","sha-256="+str(env,pin));
    aria2::A2Gid gid = 0;
    std::vector<aria2::A2Gid> all;
    auto source = str(env,url);
    int rc;
    if (mode == 2) rc = aria2::addTorrent(session, &gid, source, opts);
    else if (mode == 3) rc = aria2::addMetalink(session, &all, source, opts);
    else rc = aria2::addUri(session, &gid, {source}, opts);
    if (gid) all.push_back(gid);
    if (rc || all.empty()) return nullptr;
    auto result = env->NewLongArray(all.size());
    std::vector<jlong> ids(all.begin(),all.end());
    if (result) env->SetLongArrayRegion(result,0,ids.size(),ids.data());
    return result;
} catch (...) { return nullptr; }

METHOD(jboolean, tick)(JNIEnv*, jclass) try {
    return session && aria2::run(session, aria2::RUN_ONCE) > 0;
} catch (...) { return false; }

METHOD(jlongArray, read)(JNIEnv* env, jclass, jlong id) try {
    if (!session) return nullptr;
    std::unique_ptr<aria2::DownloadHandle, decltype(&aria2::deleteDownloadHandle)>
        item(aria2::getDownloadHandle(session,id), aria2::deleteDownloadHandle);
    if (!item) return nullptr;
    auto map = item->getBitfield();
    std::vector<jlong> values = {item->getStatus(), item->getCompletedLength(), item->getTotalLength(),
        item->getDownloadSpeed(), item->getConnections(), item->getErrorCode(),
        flow_map(reinterpret_cast<const uint8_t*>(map.data()),map.size(),item->getNumPieces())};
    for (auto child : item->getFollowedBy()) values.push_back(child);
    auto result = env->NewLongArray(values.size());
    if (result) env->SetLongArrayRegion(result,0,values.size(),values.data());
    return result;
} catch (...) { return nullptr; }

METHOD(void, halt)(JNIEnv*, jclass, jlong id) try {
    if (session) aria2::removeDownload(session,id,true);
} catch (...) {}

METHOD(void, close)(JNIEnv*, jclass) {
    auto* s=session;
    session=nullptr;
    if (s) try {
        aria2::shutdown(s,true);
        aria2::run(s,aria2::RUN_DEFAULT);
        aria2::sessionFinal(s);
    } catch (...) {}
}
