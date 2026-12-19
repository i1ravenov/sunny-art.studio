package studio.sunnyart.common;

/**
 * A resource does not exist or belongs to someone else. Both cases look the same to
 * the caller (404), so ownership is never revealed (SEC-02).
 */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String resource) {
        super(resource + " not found");
    }
}
