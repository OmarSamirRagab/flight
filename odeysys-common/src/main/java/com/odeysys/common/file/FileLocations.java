package com.odeysys.common.file;

/**
 * Where an app keeps its files; each app provides one bean.
 *
 * @param root      legacy {@code jboss.home.dir}: stored files are {@code <root>/fstore/...} and the database keeps
 *                  paths like {@code /fstore/airline/images/MS.jpg}
 * @param uploadDir legacy {@code uplift.temp.dir.path}: where uploads wait until a form that uses them is saved
 * @param storePath where {@link AttachmentStore} keeps files, relative to {@code root} (e.g. {@code /fstore/uploads/})
 */
public record FileLocations(String root, String uploadDir, String storePath) {
}
