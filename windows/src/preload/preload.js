'use strict';

const { contextBridge, ipcRenderer, webUtils } = require('electron');

function onEvent(channel, callback) {
  const listener = (_, data) => callback(data);
  ipcRenderer.on(channel, listener);
  return () => ipcRenderer.removeListener(channel, listener);
}

contextBridge.exposeInMainWorld('zirnevisApi', {
  getPathForFile: (file) => {
    try {
      return webUtils.getPathForFile(file);
    } catch {
      return file && file.path ? file.path : '';
    }
  },
  bootstrap: () => ipcRenderer.invoke('app:bootstrap'),
  updateSettings: (patch) => ipcRenderer.invoke('app:updateSettings', patch),
  openExternal: (url) => ipcRenderer.invoke('app:openExternal', url),
  showInFolder: (targetPath) => ipcRenderer.invoke('app:showInFolder', targetPath),
  openPath: (targetPath) => ipcRenderer.invoke('app:openPath', targetPath),

  // Dialogs
  pickMedia: (opts) => ipcRenderer.invoke('dialog:pickMedia', opts),
  pickSubtitle: () => ipcRenderer.invoke('dialog:pickSubtitle'),
  pickFont: () => ipcRenderer.invoke('dialog:pickFont'),
  pickModel: () => ipcRenderer.invoke('dialog:pickModel'),
  pickFolder: () => ipcRenderer.invoke('dialog:pickFolder'),
  saveFile: (opts) => ipcRenderer.invoke('dialog:saveFile', opts),

  // Media
  probeMedia: (filePath) => ipcRenderer.invoke('media:probe', filePath),
  extractWaveform: (filePath) => ipcRenderer.invoke('media:waveform', filePath),
  buildPreviewProxy: (projectId, videoPath) => ipcRenderer.invoke('media:buildProxy', { projectId, videoPath }),
  toMediaUrl: (filePath) => ipcRenderer.invoke('media:toMediaUrl', filePath),

  // Models
  getModelStatus: () => ipcRenderer.invoke('models:status'),
  selectModel: (modelId) => ipcRenderer.invoke('models:select', modelId),
  deleteModel: (modelId) => ipcRenderer.invoke('models:delete', modelId),
  downloadModel: (modelId) => ipcRenderer.invoke('models:download', modelId),
  cancelModelDownload: () => ipcRenderer.invoke('models:cancelDownload'),
  onModelDownloadProgress: (cb) => onEvent('models:downloadProgress', cb),

  // NVIDIA CUDA GPU Turbo for Whisper
  getGpuStatus: (forceRefresh = false) => ipcRenderer.invoke('gpu:status', forceRefresh),
  setGpuEnabled: (enabled, deviceIndex) => ipcRenderer.invoke('gpu:setEnabled', { enabled, deviceIndex }),
  installGpuTurbo: (variantId) => ipcRenderer.invoke('gpu:install', variantId),
  cancelGpuInstall: () => ipcRenderer.invoke('gpu:cancelInstall'),
  importGpuZip: () => ipcRenderer.invoke('gpu:importZip'),
  uninstallGpuTurbo: () => ipcRenderer.invoke('gpu:uninstall'),
  onGpuDownloadProgress: (cb) => onEvent('gpu:downloadProgress', cb),

  // Projects, Styles, Fonts, Vocabulary
  listProjects: () => ipcRenderer.invoke('projects:list'),
  getProject: (id) => ipcRenderer.invoke('projects:get', id),
  saveProject: (project) => ipcRenderer.invoke('projects:save', project),
  deleteProject: (id) => ipcRenderer.invoke('projects:delete', id),
  renameProject: (id, title) => ipcRenderer.invoke('projects:rename', { id, title }),
  duplicateProject: (id) => ipcRenderer.invoke('projects:duplicate', id),
  createProjectFromSubtitle: (payload) => ipcRenderer.invoke('projects:createFromSubtitle', payload),
  parseSubtitleFile: (filePath) => ipcRenderer.invoke('subtitles:parseFile', filePath),
  saveCustomStyle: (name, config) => ipcRenderer.invoke('styles:save', { name, config }),
  deleteCustomStyle: (id) => ipcRenderer.invoke('styles:delete', id),
  deleteCustomFont: (filePath) => ipcRenderer.invoke('fonts:delete', filePath),
  saveVocabulary: (vocab) => ipcRenderer.invoke('vocab:save', vocab),

  // Transcription
  startTranscription: (filePath, options) => ipcRenderer.invoke('transcribe:start', { filePath, options }),
  cancelTranscription: () => ipcRenderer.invoke('transcribe:cancel'),
  onTranscribeProgress: (cb) => onEvent('transcribe:progress', cb),

  // Batch Queue
  batchAddFiles: (filePaths) => ipcRenderer.invoke('batch:addFiles', filePaths),
  batchRemoveItem: (id) => ipcRenderer.invoke('batch:removeItem', id),
  batchClearCompleted: () => ipcRenderer.invoke('batch:clearCompleted'),
  batchStart: (options, autoExports) => ipcRenderer.invoke('batch:start', { options, autoExports }),
  batchCancel: () => ipcRenderer.invoke('batch:cancel'),
  onBatchUpdate: (cb) => onEvent('batch:update', cb),

  // Exports
  exportSubtitleFile: (project, format, outputPath) => ipcRenderer.invoke('export:subtitleFile', { project, format, outputPath }),
  beginVideoExport: (params) => ipcRenderer.invoke('export:beginVideo', params),
  pushExportFrame: (pngBytes, repeatCount) => ipcRenderer.invoke('export:pushFrame', { pngBytes, repeatCount }),
  finishVideoExport: () => ipcRenderer.invoke('export:finishVideo'),
  cancelVideoExport: () => ipcRenderer.invoke('export:cancelVideo'),
  onExportProgress: (cb) => onEvent('export:progress', cb)
});
