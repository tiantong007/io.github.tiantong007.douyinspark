// ============================================================
// 环境自检脚本（不碰无障碍，先验证 Rhino + 桥是否通）
// 由 AutoJsRuntime.runAsset(ctx, api, "scripts/smoke.js") 启动
// ============================================================

toast("自检开始");
log("=== 环境自检 ===");

// 1) sleep
var t0 = Date.now();
sleep(120);
log("[1] sleep 120ms 实测 " + (Date.now() - t0) + "ms");

// 2) 文件（会落到 /sdcard/Android/data/<包名>/files/脚本/.smoke）
var dir = "/sdcard/脚本";
files.ensureDir(dir);
var p = dir + "/.smoke";
files.write(p, "ok " + Date.now());
log("[2] 写文件 " + p + " => " + files.exists(p) + " 内容=" + files.read(p));
files.remove(p);
log("[2] 删除后 exists = " + files.exists(p));

// 3) device
log("[3] 屏幕 " + device.width + "x" + device.height + "  SDK=" + device.sdkInt);

// 4) currentPackage / shell
log("[4] currentPackage = " + currentPackage());
log("[4] shell echo = " + shell("echo hello-spark"));

// 5) 线程
var done = false;
threads.start(function () {
    sleep(50);
    done = true;
    log("[5] 子线程执行完成");
});

// 6) 无障碍
sleep(200);
log("[6] 无障碍服务 = " + (auto.service ? "已连接" : "未连接（脚本 UI 动作会失败）"));

log("=== 自检完成 done=" + done + " ===");
toast("自检完成，看日志");
