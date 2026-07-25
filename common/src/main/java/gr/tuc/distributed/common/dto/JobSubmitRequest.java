package gr.tuc.distributed.common.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class JobSubmitRequest {

    @NotBlank
    private String dataId;

    @NotBlank
    private String codeId;

    @Min(1)
    private int numReducers = 1;
}
