package co.ehealth.platform.patientcare;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

// A consultation form a stream reason opens (V89). subStreamId null: a form
// for the stream itself.
@Entity
@Table(name = "consultation_form_links")
public class ConsultationFormLink {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "stream_code", nullable = false, length = 30)
    private String streamCode;

    @Column(name = "sub_stream_id")
    private UUID subStreamId;

    @Column(name = "form_code", nullable = false, length = 60)
    private String formCode;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    protected ConsultationFormLink() {
    }

    public ConsultationFormLink(String streamCode, UUID subStreamId, String formCode, int sortOrder) {
        this.streamCode = streamCode;
        this.subStreamId = subStreamId;
        this.formCode = formCode;
        this.sortOrder = sortOrder;
    }

    public UUID getId() {
        return id;
    }

    public String getStreamCode() {
        return streamCode;
    }

    public UUID getSubStreamId() {
        return subStreamId;
    }

    public String getFormCode() {
        return formCode;
    }

    public int getSortOrder() {
        return sortOrder;
    }
}
