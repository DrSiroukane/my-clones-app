package app.myclones;

/** One copy: a website with its own login. */
final class Space {
    /** Names the folder that holds this copy's login. Never reused, so a new copy can't see an old one's data. */
    String id;
    /** Which of the app's separate processes runs it, from 1 to SpaceList.MAX. */
    int slot;
    /** Counts the copies of one site: Claude 1, Claude 2 and so on. */
    int number;
    String name, url;
}
