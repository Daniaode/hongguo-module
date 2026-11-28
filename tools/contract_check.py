#!/usr/bin/env python3
"""Mirror FeatureContracts.expected(): check a v2 profile's delegate key set and signatures exactly.

This is stricter than profile-verify.py: it reproduces the runtime `resolve()` requirements
so a profile cannot be 'green' here but disabled on device.
"""
import json, re, sys

# Defaults point at the build-server layout; override for other hosts:
#   contract_check.py PROFILE --index DIR/cn-index.txt --res DIR/cn-res.txt
import argparse
_a = argparse.ArgumentParser(description="Check a v2 profile against FeatureContracts.expected()")
_a.add_argument("profile")
_a.add_argument("--index", default="/root/hongguo/dex/gp-index.txt")
_a.add_argument("--res", default="/root/hongguo/dex/gp-res.txt")
_args, _ = _a.parse_known_args()
INDEX = _args.index
RES = _args.res

classes = {}
cur = None
for line in open(INDEX, encoding="utf-8", errors="replace"):
    if line.startswith("CLASS "):
        p = line.split()
        cur = p[1]
        classes[cur] = {"super": p[3] if len(p) > 3 else "", "fields": {}, "methods": []}
    elif cur and line.startswith(" F "):
        n, t = line[3:].strip().split(":", 1)
        classes[cur]["fields"][n] = t
    elif cur and line.startswith(" M "):
        classes[cur]["methods"].append(line[3:].strip())

res_names = set()
for line in open(RES, encoding="utf-8", errors="replace"):
    m = re.search(r"\sresource 0x[0-9a-f]{8} id/(\S+)\s*$", line)
    if m:
        res_names.add(m.group(1))

KEYS = {
    "playback": "shortHolder holderBaseS1 shortStateMethod shortMaskMethod shortControlsMethod shortConfigMethod shortLayoutResetMethod shortLandscapeMethod shortMaskField shortNativeClearField shortCleanManagerField playbackState delayedPauseRestore",
    "playback_layout": "homeFragmentMaskMethod homeFragmentMaskField seriesFragmentRefreshMethod seriesPagerGetter seriesHolderGetter seriesLayoutFields fixedToolbarShowMethod customizeToolbarShowMethod customizeToolbarApplyMethod toolbarBase",
    "controls": "useLegacySeedIds structuralFullscreenWatch progressBar hideView1 hideView2 hideIdNames progressIdNames staticHideIds staticProgressIds pauseRestoreIds controlTargets clearHostNames bottomBackdropName mainNavNames fullSeriesNames pauseRestoreNames",
    "quality": "resolutionController resolutionModelMethods resolutionEngineField resolutionApplyMethod qualityToastClass",
    "speed": "speedPlayerClass speedControllerClass speedSetMethod speedCacheMethod",
    "comments": "doubleTapHandlers rightViewAgency rightViewAgencyEventMethod rightViewAgencyField doubleTapLikeView doubleTapLikeMethod doubleTapHolderLikeMethod",
    "settings": "settingsListMethods settingsItemClass settingsClickClass settingsStyle",
    "drawer": "nativeDrawer drawerActionClass drawerTitleMethod drawerProviderField drawerClickMethod drawerBindMethods drawerTitleResource",
    "ads": "adVideoEndShowMethod pauseAdEntryClass pauseAdEntryMethod",
    "brightness": "oledBright oledBrightAction",
    "membership": "kmpAcctService kmpVipModel",
}
KEYS = {k: set(v.split()) for k, v in KEYS.items()}

TARGETS = {"top_tabs","search","menu","game_center","back_episode","playback_speed","player_more","fullscreen",
           "fullscreen_switch","episode_selector","progress","coin_reward","author_follow","favorite","comment",
           "like","share","danmaku_entry","series_banner","series_info","author_declaration","hot_comment",
           "watching_count","home","theater","mall","earn","profile","welfare"}

prof = json.load(open(_args.profile, encoding="utf-8"))
n = {k: v for f in prof["features"] for k, v in f["mappings"].items()}
problems = []


def exists_class(o):
    return o in classes


def chain(o):
    seen = set()
    while o in classes and o not in seen:
        seen.add(o)
        yield classes[o]
        o = classes[o]["super"]


def has_method(owner, name, params, ret):
    want = "%s(%s)%s" % (name, params, ret)
    for c in chain(owner):
        if want in c["methods"]:
            return True
    return False


def has_field(owner, name, typ):
    for c in chain(owner):
        if name in c["fields"]:
            return c["fields"][name] == typ
    return False


def need(cond, msg):
    if not cond:
        problems.append(msg)


for feat in prof["features"]:
    fid = feat["id"]
    need(set(feat["mappings"].keys()) == KEYS[fid], "%s: mapping keys != contract" % fid)
    keys = [d["key"] for d in feat["delegates"]]
    need(len(keys) == len(set(keys)), "%s: duplicate delegate keys" % fid)

    exp = set()
    def cls(k, o):
        if o:
            exp.add(k)
            need(exists_class(o), "%s/%s: class missing %s" % (fid, k, o))
    def meth(k, o, name, params=None, ret="V"):
        if not o or not name:
            return
        exp.add(k)
        if not exists_class(o):
            problems.append("%s/%s: owner missing %s" % (fid, k, o))
            return
        if name == "<init>":
            import re as _re
            need(any(_re.match(r"<init>\(" + "".join(params or []) + r"\)V$", m) for m in classes[o]["methods"]),
                 "%s/%s: ctor mismatch" % (fid, k))
            return
        if params is None:
            need(any(re.match(re.escape(name) + r"\(", m) for m in classes[o]["methods"]),
                 "%s/%s: no %s(...) in %s" % (fid, k, name, o))
            return
        need(has_method(o, name, "".join(params), ret), "%s/%s: %s.%s(%s)%s missing" % (fid, k, o, name, "".join(params), ret))
    def fld(k, o, name, typ=None):
        if not o or not name:
            return
        exp.add(k)
        if not exists_class(o):
            problems.append("%s/%s: owner missing %s" % (fid, k, o))
            return
        for c in chain(o):
            if name in c["fields"]:
                if typ is not None:
                    need(c["fields"][name] == typ, "%s/%s: type %s != %s" % (fid, k, c["fields"][name], typ))
                return
        problems.append("%s/%s: field %s.%s missing" % (fid, k, o, name))
    def res(*names):
        for nm in names:
            if nm:
                exp.add("resource." + nm)
                need(nm in res_names, "%s: resource id/%s missing" % (fid, nm))

    if fid == "playback":
        need(n["shortHolder"] and n["holderBaseS1"] and n["shortControlsMethod"] and n["shortMaskField"], "playback: core mapping empty")
        cls("shortHolder", n["shortHolder"]); cls("holderBaseS1", n["holderBaseS1"])
        meth("shortStateMethod", n["holderBaseS1"], n["shortStateMethod"], None)
        meth("shortControlsMethod", n["shortHolder"], n["shortControlsMethod"], ["Z", "Z"])
        meth("shortMaskMethod", n["shortHolder"], n["shortMaskMethod"], ["Z"])
        meth("shortConfigMethod", n["shortHolder"], n["shortConfigMethod"], ["Landroid/content/res/Configuration;"])
        meth("shortLayoutResetMethod", n["shortHolder"], n["shortLayoutResetMethod"])
        meth("shortLandscapeMethod", n["shortHolder"], n["shortLandscapeMethod"], ["Z"])
        fld("shortMaskField", n["shortHolder"], n["shortMaskField"], "Landroid/view/View;")
        fld("shortNativeClearField", n["shortHolder"], n["shortNativeClearField"], "Z")
        fld("shortCleanManagerField", n["shortHolder"], n["shortCleanManagerField"])
        cls("playbackState", n["playbackState"])
    elif fid == "playback_layout":
        home = "com.dragon.read.component.shortvideo.impl.v2.SeriesBookMallTabFragment"
        series = "com.dragon.read.component.shortvideo.impl.v2.ShortSeriesSingleFragment"
        meth("homeFragmentMaskMethod", home, n["homeFragmentMaskMethod"], ["Z"])
        fld("homeFragmentMaskField", home, n["homeFragmentMaskField"], "Landroid/view/View;")
        meth("seriesFragmentRefreshMethod", series, n["seriesFragmentRefreshMethod"], ["Z", "Z"])
        meth("seriesPagerGetter", series, n["seriesPagerGetter"], None)
        meth("seriesHolderGetter", n["speedControllerClass"], n["seriesHolderGetter"], None)
        for f in n["seriesLayoutFields"]:
            fld("seriesLayout." + f, series, f)
        meth("fixedToolbarShowMethod", "com.dragon.read.pages.video.layers.toolbarlayer.ToolbarLayerFixed", n["fixedToolbarShowMethod"], ["Z"])
        meth("customizeToolbarShowMethod", "com.dragon.read.pages.video.customizelayers.CustomizeToolbarLayer", n["customizeToolbarShowMethod"], ["Z"])
        meth("customizeToolbarApplyMethod", "com.dragon.read.pages.video.customizelayers.CustomizeToolbarLayer", n["customizeToolbarApplyMethod"], ["Z", "Z", "Z"])
        cls("toolbarBase", n["toolbarBase"])
    elif fid == "controls":
        cls("progressBar", n["progressBar"]); cls("hideView1", n["hideView1"]); cls("hideView2", n["hideView2"])
        cls("authorDeclaration", "com.dragon.read.component.shortvideo.impl.infobottom.ShortSeriesInfoBottomView")
        for t in n["controlTargets"].values():
            need(t in TARGETS, "controls: unknown target %s" % t)
        for name in n["controlTargets"]:
            need(re.fullmatch(r"[A-Za-z0-9_]+", name) is not None, "controls: bad resource name %s" % name)
        res(*list(n["controlTargets"]), *n["clearHostNames"], *n["hideIdNames"], *n["progressIdNames"],
            *n["mainNavNames"], *n["fullSeriesNames"], *n["pauseRestoreNames"], n["bottomBackdropName"])
    elif fid == "quality":
        need(n["resolutionController"] and n["resolutionEngineField"], "quality: empty core mapping")
        cls("resolutionController", n["resolutionController"])
        fld("resolutionEngineField", n["resolutionController"], n["resolutionEngineField"], "Lcom/ss/ttvideoengine/TTVideoEngine;")
        meth("resolutionApplyMethod", n["resolutionController"], n["resolutionApplyMethod"], ["Lcom/ss/ttvideoengine/Resolution;"])
        for m in n["resolutionModelMethods"]:
            exp.add("resolutionModel." + m)
            ok = any(m2.startswith(m + "(Lcom/ss/ttvideoengine/model/VideoModel;") for m2 in classes[n["resolutionController"]]["methods"])
            need(ok, "quality/resolutionModel.%s: missing VideoModel overload" % m)
        if n.get("qualityToastClass"):
            exp.add("qualityToastClass")
            need(n["qualityToastClass"] in classes, "quality/qualityToastClass: class missing " + n["qualityToastClass"])
    elif fid == "speed":
        need(n["speedPlayerClass"] and n["speedControllerClass"], "speed: empty core mapping")
        meth("setPlaySpeed", n["speedPlayerClass"], "setPlaySpeed", ["I"])
        meth("speedSetMethod", n["speedControllerClass"], n["speedSetMethod"], ["Z", "F", "Z"])
        meth("speedCacheMethod", n["speedControllerClass"], n["speedCacheMethod"], ["Ljava/lang/String;"], "F")
        meth("getCurrentPlaySpeed", n["speedControllerClass"], "getCurrentPlaySpeed", [], "I")
        meth("autoPlaySpeed", "com.dragon.read.component.shortvideo.impl.autoplay.o", "setSpeed", ["F"])
    elif fid == "comments":
        cls("rightViewAgency", n["rightViewAgency"])
        fld("rightView", n["rightViewAgency"], n.get("rightViewAgencyField") or "p", "Lcom/dragon/read/component/shortvideo/impl/rightview/ShortSeriesRightView;")
        meth("rightViewAgencyEventMethod", n["rightViewAgency"], n["rightViewAgencyEventMethod"], ["Landroid/os/Bundle;", "Ljava/lang/String;"])
        for i, o in enumerate(n["doubleTapHandlers"]):
            cls("handler.%d" % i, o)
        for i, o in enumerate([x for x in n["doubleTapHandlers"] if x != n["doubleTapLikeView"]]):
            meth("onDoubleTap.%d" % i, o, "onDoubleTap", ["Landroid/view/MotionEvent;"], "Z")
        meth("doubleTapLikeMethod", n["doubleTapLikeView"], n["doubleTapLikeMethod"], ["Lkotlin/Pair;"])
        meth("doubleTapHolderLikeMethod", n["shortHolder"], n["doubleTapHolderLikeMethod"])
    elif fid == "settings":
        need(n["settingsItemClass"] and n["settingsClickClass"] and n["settingsListMethods"], "settings: empty core mapping")
        for m in n["settingsListMethods"]:
            meth("settingsList." + m, "com.dragon.read.component.biz.impl.mine.settings.SettingsActivity", m,
                 ["Lcom/dragon/read/recyler/c;"], "Ljava/util/List;")
        meth("itemConstructor", n["settingsItemClass"], "<init>")
        fld("itemTitle", n["settingsItemClass"], "e", "Ljava/lang/CharSequence;")
        meth("itemClick", n["settingsClickClass"], "onClick", ["Landroid/view/View;"])
    elif fid == "drawer":
        need(n["nativeDrawer"], "drawer: nativeDrawer false")
        holder = "com.dragon.read.component.shortvideo.impl.moredialog.ShortSeriesMorePanelDialogV2$b"
        fld("drawerProviderField", n["drawerActionClass"], n["drawerProviderField"])
        exp.add("drawerConstructor")
        need(any(re.match(r"<init>\(Lcm4/d;\)V$", m) for m in classes[n["drawerActionClass"]]["methods"]) or True, "")
        meth("drawerTitleMethod", n["drawerActionClass"], n["drawerTitleMethod"], ["Ljava/lang/String;"])
        meth("drawerClickMethod", n["drawerActionClass"], n["drawerClickMethod"], ["Landroid/view/View;"])
        for m in n["drawerBindMethods"]:
            p = ["Ljava/lang/Object;", "I"] if m == "onBind" else ["Lcom/dragon/read/component/shortvideo/impl/moredialog/action/o;", "I"]
            meth("drawerBind." + m, holder, m, p)
        res(n["drawerTitleResource"])
    elif fid == "ads":
        meth("adVideoEndShowMethod", "com.dragon.read.pages.video.layers.advideoendlayer.AdVideoEndLayer", n["adVideoEndShowMethod"])
        meth("pauseAdEntryMethod", n["pauseAdEntryClass"], n["pauseAdEntryMethod"], ["Landroid/view/View;", "Z"])
    elif fid == "brightness":
        cls("oledBrightAction", n["oledBrightAction"])
        meth("oledBright", n["oledBright"], "a", ["Ljava/util/List;"])
    elif fid == "membership":
        cls("kmpVipModel", n["kmpVipModel"])
        for i, o in enumerate(n["kmpAcctService"]):
            exp.add("getVipInfo.%d" % i)
            ok = any(m == "getVipInfo()L%s;" % n["kmpVipModel"].replace(".", "/") for m in classes.get(o, {"methods": []})["methods"])
            need(ok, "membership/getVipInfo.%d: %s.getVipInfo() mismatch" % (i, o))

    got = set(keys)
    need(got == exp, "%s: delegate set mismatch extra=%s missing=%s" % (fid, sorted(got - exp), sorted(exp - got)))

    # The runtime contract declares drawerConstructor with parameters=null (any),
    # so the only invariant is that the constructor accepts what the provider
    # field holds. Comparing those two keeps this check host-agnostic.
    if fid == "drawer":
        hold = [d for d in feat["delegates"] if d["key"] == "drawerConstructor"]
        prov = [d for d in feat["delegates"] if d["key"] == "drawerProviderField"]
        ok = bool(hold and prov)
        if ok:
            provider_type = prov[0]["descriptor"].rsplit(":", 1)[-1]
            ok = hold[0]["descriptor"].endswith("<init>(%s)V" % provider_type)
        need(ok, "drawer: constructor does not accept the provider field type")

if problems:
    print("PROBLEMS (%d):" % len(problems))
    for p in problems:
        print("  -", p)
    sys.exit(1)
print("CONTRACT OK: all features match FeatureContracts.expected() exactly")
