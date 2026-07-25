package gr.tuc.distributed.common.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FileUploadResponse {

    /**ID that clients pass back in subsequent requests. */
    private String id;

    /** Internal MinIO path where the object was stored. */
    private String storagePath;

    /** Original filename as uploaded by the user */
    private String originalName;
}
