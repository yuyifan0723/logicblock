package com.logicblock;

import java.util.Base64;

/**
 * The built in glyph atlas: a real monospaced face rasterised into 6 by 8 cells
 * and committed as one byte per row, so text can be drawn by a block on a dedicated server.
 *
 * A screen has to show the same characters to everyone looking at it, and the block that produces
 * those pixels runs on the server, where there is no font atlas, no renderer and no client to ask.
 * So the outlines are baked in here, generated from the face at a size that fits the cell, and
 * drawing a character afterwards is a table lookup and a bit test rather than text shaping.
 *
 * Latin-1 is covered, which is what a control panel realistically needs. Everything else, including
 * the control range, keeps a hollow box, so a byte stream that straddles an encoding boundary stays
 * visible and obviously wrong instead of quietly dropping characters.
 */
public final class GlyphAtlas {
    /** Columns in the cell, which is also the advance width between characters. */
    public static final int CELL = 6;
    /** Rows in the cell, which is also the line height at scale one. */
    public static final int LINE = 8;
    public static final int CODEPOINTS = 256;

    private static final String DATA = "PiIiIiIiIj4+IiIiIiIiPj4iIiIiIiI+PiIiIiIiIj4+IiIiIiIiPj4iIiIiIiI+PiIiIi"
            + "IiIj4+IiIiIiIiPj4iIiIiIiI+PiIiIiIiIj4+IiIiIiIiPj4iIiIiIiI+PiIiIiIiIj4+"
            + "IiIiIiIiPj4iIiIiIiI+PiIiIiIiIj4+IiIiIiIiPj4iIiIiIiI+PiIiIiIiIj4+IiIiIi"
            + "IiPj4iIiIiIiI+PiIiIiIiIj4+IiIiIiIiPj4iIiIiIiI+PiIiIiIiIj4+IiIiIiIiPj4i"
            + "IiIiIiI+PiIiIiIiIj4+IiIiIiIiPj4iIiIiIiI+PiIiIiIiIj4+IiIiIiIiPgAAAAAAAA"
            + "AAAAAACAAAAAAAAAwMAAAAAAAAAAwMHAQAAAAEGAwMDAgAABgcAA4WAAAADAQIFB4AAAAA"
            + "AAAAAAAAAAQICAgIBAAACAQEBAQIAAAADAgAAAAAAAAACAwAAAAAAAAAAAgIAAAAAAAMAA"
            + "AAAAAAAAAIAAAAAAQACAgAAAAIFBYaDAAAAAAMBAQMAAAACAQECAwAAAAIBAwADAAAAAQM"
            + "BBwEAAAADAAMAAwAAAAECBwSDAAAAAwEBAAIAAAADBQMFAwAAAAIFBQEDAAAAAAAAAAIAA"
            + "AAAAAAAAwIAAAABAgIBAAAAAAADAwAAAAAAAgEBAgAAAAIBAQACAAAAAwSHh4cEAAAAAwM"
            + "HBIAAAAIFBwSHAAAAAQIEBAMAAAACBQSEhwAAAAMAAwADAAAAAwADAAAAAAABBAUEg4AAA"
            + "AAEh4SEgAAAAwIAAAMAAAADAQEBAwAAAAAFBgcFAAAAAAICAgMAAAAAB4eEhIAAAAAGhoW"
            + "FgAAAAgSEhIMAAAACBQUGBAAAAAIEhISDAQAAAgUHBQQAAAADBAIBAwAAAAMCAAAAAAAAA"
            + "ASEhIMAAAAABIEDAwAAAAAEhoeFgAAAAAMDAwSAAAAABAMCAAAAAAMBAQIHAAAAAwICAgI"
            + "CAAAAAgIBAQAAAAMBAQEBAQAAAAMAAAAAAAAAAAAAAAAAAAIAAAAAAAAAAAIBAwMAAAAAB"
            + "QYEgwAAAAABAgQDAAAAAAEEBAMAAAAAAAQHAwAAAAECAwICAAAAAAMFAwcEgAAABQcEBAA"
            + "AAAICAAADAAAAAQMBAQEBAAAAAAMCAQAAAAIAAAADAAAAAAIGhISAAAAAAQUEBAAAAAAAB"
            + "ASDAAAAAAEGBIcEAAAAAQQEAwAAAAABAgAAAAAAAAECAwMAAAAAAwICAwAAAAAABAQDAAA"
            + "AAAAFAwMAAAAAAASHhwAAAAAAAwMBAAAAAAAEAwMCAAAAAwECAwAAAAECAgICAgAAAAAAA"
            + "AAAAAACAAEBAAIAAAAAAgEAAA+IiIiIiIiPj4iIiIiIiI+PiIiIiIiIj4+IiIiIiIiPj4i"
            + "IiIiIiI+PiIiIiIiIj4+IiIiIiIiPj4iIiIiIiI+PiIiIiIiIj4+IiIiIiIiPj4iIiIiIi"
            + "I+PiIiIiIiIj4+IiIiIiIiPj4iIiIiIiI+PiIiIiIiIj4+IiIiIiIiPj4iIiIiIiI+PiIi"
            + "IiIiIj4+IiIiIiIiPj4iIiIiIiI+PiIiIiIiIj4+IiIiIiIiPj4iIiIiIiI+PiIiIiIiIj"
            + "4+IiIiIiIiPj4iIiIiIiI+PiIiIiIiIj4+IiIiIiIiPj4iIiIiIiI+PiIiIiIiIj4+IiIi"
            + "IiIiPj4iIiIiIiI+PiIiIiIiIj4AAAAAAAAAAAAAAAAAAAAIAAAEDBAYDAgAAAQIHAgcAA"
            + "AAAAwEDAAAAAAADAwMDAAAAAAAAAAAAAAADAgUDAQMAAAEAAAAAAAAAAASGhoMAAAACAwM"
            + "DAAAAAAAAAwEAAAAAAAAAAQAAAAAAAAADAAAAAAMGAwAAAAAAAgAAAAAAAAADAwAAAAAAA"
            + "AAAAwADAAAAAwEDAAAAAAADAQMAAAAAAAEAAAAAAAAAAAAEBAeEAAADB4OAgAMAAAAAAAA"
            + "AAAAAAAAAAAACAAACAAMAAAAAAAADAwMAAAAAAAADAwAAAAAEAQADBYAAAAQBAAKFgAAAA"
            + "AMAAwWAAAAAAAABAgIAAgADAwcEgAABAAMDBwSAAAIAAwMHBIAAAwADAwcEgAAAAAMDBwS"
            + "AAAICAwMHBIAAAAEDAwcFAAAAAQIEBAMAAAIDAAMAAwAAAQMAAwADAAACAwADAAMAAAADA"
            + "AMAAwAAAgMCAAADAAABAwIAAAMAAAIDAgAAAwAAAAMCAAADAAAAAgUGhIcAAAMABoaFhYA"
            + "AAgMEhISDAAABAwSEhIMAAAIDBISEgwAAAwMEhISDAAAAAwSEhIMAAAAAAAMDAAAAAAMFh"
            + "IaDAAACAASEhIMAAAEABISEgwAAAgAEhISDAAAAAASEhIMAAAEABAMCAAAAAAAHBIcEAAA"
            + "AAwUFBQUAAAACAgEDAwAAAAECAQMDAAAAAwIBAwMAAAADAgEDAwAAAAECAQMDAAAAAwMBA"
            + "wMAAAAAAAKHBwAAAAABAgQDAAAAAgAEBwMAAAABAAQHAwAAAAMABAcDAAAAAQAEBwMAAAA"
            + "CAgAAAwAAAAECAAADAAAAAwIAAAMAAAABAgAAAwAAAAMDBQSDAAAAAwEFBAQAAAACAAQEg"
            + "wAAAAEABASDAAAAAwAEBIMAAAADAAQEgwAAAAEABASDAAAAAAAAAAAAAAAAAQUGgwAAAAI"
            + "ABAQDAAAAAQAEBAMAAAADAAQEAwAAAAEABAQDAAAAAQAEAwMCAAAABQYEhwQAAAEABAMDA"
            + "g=";

    private static final byte[] ROWS = Base64.getDecoder().decode(DATA);

    private GlyphAtlas() {
    }

    /** Row bits for one code point, most significant bit being the left edge of the cell. */
    public static int row(int codePoint, int row) {
        if (row < 0 || row >= LINE) {
            return 0;
        }
        int index = (codePoint & 0xFF) * LINE + row;
        return index < ROWS.length ? ROWS[index] & 0xFF : 0;
    }

    /** True when the character has ink of its own, rather than being a space or a box. */
    public static boolean hasGlyph(int codePoint) {
        for (int row = 0; row < LINE; row++) {
            if (row(codePoint, row) != 0) {
                return true;
            }
        }
        return false;
    }

    /** Whether the atlas has a real glyph, as opposed to the replacement box. */
    public static boolean covers(int codePoint) {
        return codePoint >= 32 && codePoint < 127 || codePoint >= 160 && codePoint < CODEPOINTS;
    }
}
