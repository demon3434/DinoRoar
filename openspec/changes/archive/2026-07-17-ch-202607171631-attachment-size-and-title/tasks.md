## 1. 后端表结构与数据接口打通

- [x] 1.1 在后端 models.py 的 Attachment 模型中添加 title = Column(String, nullable=True) 字段
- [x] 1.2 在后端 main.py 的数据库迁移区自动检测并执行 SQL 为 attachments 添加 title 列的物理表结构原地热升级
- [x] 1.3 在后端 schemas.py 中修改 AttachmentResponse 和 CheckMd5Request，增加 title 可选字段
- [x] 1.4 在后端 attachments.py 的 /upload 接口接收 title 表单参数，在 /check-md5 接口秒传命中时克隆或更新 title 字段

## 2. Web 前端日记详情展示

- [x] 2.1 在 Web 端 diary_detail.js 中编写 formatFileSize(bytes) 通用字节大小自适应换算函数
- [x] 2.2 修改 diary_detail.js 的日记详情 HTML 生成逻辑，在渲染图片、视频、音频附件的标题处动态显示备注信息与文件大小

## 3. Android 网络与数据同步对接

- [x] 3.1 在 Android 端 DinoApiService.kt 中修改 AttachmentResponse 与 CheckMd5Payload，增加 title 可选属性
- [x] 3.2 在 DinoApiService.kt 的 uploadAttachment 上传方法中增加 @Part("title") 参数定义
- [x] 3.3 在 Android 端 SyncManager.kt 中，打通上传附件、秒传检查以及云端数据合并同步时 title 字段的双向同步

## 4. Android 端日记详情展示与弹窗

- [x] 4.1 在 Android 端 LogDetailScreen.kt 中增加 formatFileSize(bytes: Long): String 转换函数
- [x] 4.2 修改 LogDetailScreen.kt，在多媒体网格项 Box 右下角叠加半透明文件大小，在顶部叠加半透明备注标签
- [x] 4.3 修改 LogDetailScreen.kt 中的大图预览和视频播放 Dialog，在弹窗中完整渲染出该附件的备注内容
- [x] 4.4 修改音频附件的大按钮文字，追加展示文件大小和备注文字
- [x] 4.5 在 ../DinoRoar-Android/docs/ 目录下同步输出一份中文版的 Android 端附件大小和备注展示功能对接文档
