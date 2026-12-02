package io.jenkins.tools.pluginmodernizer.tui;

/**
 * One line of the doctor screen
 * @param section group the check belongs to, such as Maven or JDKs
 * @param name what is checked
 * @param value what was found
 * @param level how the value is shown
 */
public record DoctorCheck(String section, String name, String value, Level level) {

    public DoctorCheck {
        // A null value, such as java.home in a native image, would crash the table rendering
        value = value == null ? "not set" : value;
    }

    public enum Level {
        OK,
        INFO,
        WARNING,
        ERROR
    }

    public static DoctorCheck ok(String section, String name, String value) {
        return new DoctorCheck(section, name, value, Level.OK);
    }

    public static DoctorCheck info(String section, String name, String value) {
        return new DoctorCheck(section, name, value, Level.INFO);
    }

    public static DoctorCheck warning(String section, String name, String value) {
        return new DoctorCheck(section, name, value, Level.WARNING);
    }

    public static DoctorCheck error(String section, String name, String value) {
        return new DoctorCheck(section, name, value, Level.ERROR);
    }
}
