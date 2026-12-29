'use strict';

const path = require('path');
const fs = require('fs');
const os = require('os');

/**
 * Resolves binary/font/model/data paths cleanly in BOTH Dev mode,
 * Installed Windows mode (NSIS), and Portable ZIP mode!
 */
function getAppPaths(electronApp) {
  const isPackaged = Boolean(electronApp && electronApp.isPackaged);
  const resourceRoot = isPackaged
    ? process.resourcesPath
    : path.resolve(__dirname, '..', '..', 'resources');

  const exeDir = electronApp ? path.dirname(electronApp.getPath('exe')) : process.cwd();
  const portableMarker = path.join(exeDir, 'portable_data');

  // If user created a `portable_data` folder next to exe, stay 100% portable; otherwise use standard AppData\Roaming\Zirnevis Studio
  let dataDir;
  if (isPackaged && fs.existsSync(portableMarker)) {
    dataDir = portableMarker;
  } else if (electronApp) {
    dataDir = electronApp.getPath('userData');
  } else {
    dataDir = path.join(os.homedir(), '.zirnevis-studio');
  }

  const binDir = path.join(resourceRoot, 'bin');
  const bundledFontsDir = path.join(resourceRoot, 'fonts');
  const bundledModelsDir = path.join(resourceRoot, 'models');
  const iconPath = path.join(resourceRoot, 'icon.png');

  const unpackedModelsDir = path.join(dataDir, 'tinyasr_v2_models');
  const userFontsDir = path.join(dataDir, 'custom_fonts');
  const projectsDir = path.join(dataDir, 'projects');
  const cacheDir = path.join(dataDir, 'cache');
  const defaultExportsDir = electronApp
    ? path.join(electronApp.getPath('videos'), 'Zirnevis Studio')
    : path.join(os.homedir(), 'Videos', 'Zirnevis Studio');

  for (const dir of [dataDir, unpackedModelsDir, userFontsDir, projectsDir, cacheDir]) {
    fs.mkdirSync(dir, { recursive: true });
  }

  return {
    isPackaged,
    resourceRoot,
    exeDir,
    dataDir,
    binDir,
    ffmpegPath: path.join(binDir, 'ffmpeg.exe'),
    ffprobePath: path.join(binDir, 'ffprobe.exe'),
    tinyAsrCliPath: path.join(binDir, 'tinyasr-cli.exe'),
    bundledFaModelGzPath: path.join(bundledModelsDir, 'fa.tzf.gz'),
    bundledEnModelGzPath: path.join(bundledModelsDir, 'en-ru-uk.tzf.gz'),
    bundledLidModelGzPath: path.join(bundledModelsDir, 'tinylid.bin.gz'),
    bundledVadModelGzPath: path.join(bundledModelsDir, 'silero_vad.onnx.gz'),
    bundledFontsDir,
    bundledModelsDir,
    unpackedModelsDir,
    iconPath,
    userFontsDir,
    projectsDir,
    cacheDir,
    defaultExportsDir
  };
}

module.exports = { getAppPaths };
