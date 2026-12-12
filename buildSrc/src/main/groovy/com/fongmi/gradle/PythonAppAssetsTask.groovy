package com.fongmi.gradle

import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.bundling.Zip

@CacheableTask
abstract class PythonAppAssetsTask extends Zip {

    PythonAppAssetsTask() {
        archiveFileName.set('app.imy')
        preserveFileTimestamps = false
        reproducibleFileOrder = true
        metadataCharset = 'UTF-8'
        exclude '**/__pycache__/**', '**/*.pyc'
    }
}
