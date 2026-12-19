# 休止吻 APK

WebView 套壳，加载 https://xiuzhiwen.wgz00112.workers.dev/

## 打包步骤（手机/电脑浏览器都行）
1. 在 GitHub 新建一个仓库，把本文件夹里的所有文件（含隐藏的 .github 文件夹）上传到仓库根目录。
2. 打开仓库的 Actions 页面，等待 "Build APK" 运行完成（约 3-5 分钟，也可手动 Run workflow）。
3. 打开仓库的 Releases，下载 xiuzhiwen.apk 安装。

要改网址：编辑 app/src/main/java/com/xiuzhiwen/app/MainActivity.java 里的 START_URL 和 HOST。
