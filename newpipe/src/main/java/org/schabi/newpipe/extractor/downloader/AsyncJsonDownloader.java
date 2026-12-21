package org.schabi.newpipe.extractor.downloader;

import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;
import org.schabi.newpipe.extractor.localization.Localization;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public interface AsyncJsonDownloader {

    PendingResponse enqueueJsonPost(String url, Map<String, List<String>> headers, byte[] data, Localization localization);

    interface PendingResponse extends AutoCloseable {

        Response await() throws IOException, ReCaptchaException;

        @Override
        void close();
    }
}
