package gr.tuc.distributed.common.dto;

public class FileUploadResponse {

    private String id;
    private String storagePath;
    private String originalName;

    public FileUploadResponse() {
    }

    public FileUploadResponse(String id, String storagePath) {
        this.id = id;
        this.storagePath = storagePath;
    }

    public FileUploadResponse(String id, String storagePath, String originalName) {
        this.id = id;
        this.storagePath = storagePath;
        this.originalName = originalName;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getStoragePath() {
        return storagePath;
    }

    public void setStoragePath(String storagePath) {
        this.storagePath = storagePath;
    }

    public String getOriginalName() {
        return originalName;
    }

    public void setOriginalName(String originalName) {
        this.originalName = originalName;
    }
}