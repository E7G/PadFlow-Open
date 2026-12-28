package dev.e7g.padflow;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import java.util.function.UnaryOperator;

/** One picker lifetime only. IDs are positions in the immutable, locale-sorted
 * source, never positions in the current search results. No package queries. */
final class PickerIndex {
    // The panel owner submits and closes on main. A cold Han-Latin lookup
    // cannot sit ahead of a visible icon or a drag preview on the same FIFO.
    static final class Loader implements Executor, AutoCloseable {
        private final java.util.concurrent.ExecutorService icons=
                Executors.newSingleThreadExecutor(r->new Thread(r,"PadFlow-picker"));
        private FutureTask<Void> lookup;

        // One job per panel, one worker across panels. Drop canceled queue
        // entries on close. Only the worker's converter survives a quick reopen.
        private static final class Spell {
            static final ThreadPoolExecutor pool=new ThreadPoolExecutor(0,1,8,TimeUnit.SECONDS,
                    new LinkedBlockingQueue<>(),r->new Thread(r,"PadFlow-spelling"));
        }

        @Override public void execute(Runnable job) { icons.execute(job); }
        boolean isShutdown() { return icons.isShutdown(); }

        boolean spell(Runnable job) {
            if (lookup!=null || isShutdown()) return false;
            lookup=new FutureTask<>(job,null);
            Spell.pool.execute(lookup);
            return true;
        }

        @Override public void close() {
            if (lookup!=null) {
                lookup.cancel(true);
                Spell.pool.remove(lookup);
            }
            icons.shutdownNow();
        }
    }

    private final String[] labels;
    private final int[] order,visible;
    private String query="",latin="";
    private Spelling[] spellings;
    private int size;

    PickerIndex(int count,IntFunction<String> label) {
        labels=new String[count];
        order=new int[count];
        visible=new int[count];
        for (int i=0;i<count;i++) {
            labels[i]=label.apply(i).toLowerCase(Locale.ROOT);
            order[i]=visible[i]=i;
        }
        size=count;
    }

    int size() { return size; }
    int id(int position) { return position<0 || position>=size ? -1 : visible[position]; }
    boolean bound(int position,long expected) {
        return expected>=0 && id(position)==expected;
    }

    // Stable partition of the already sorted source. No collation or
    // rebuilding component strings on the UI thread after a long press.
    void rank(Set<String> pins,IntFunction<String> key) {
        int first=0,last=order.length;
        for (int i=0;i<order.length;i++) {
            if (pins.contains(key.apply(i))) order[first++]=i;
            else order[--last]=i;
        }
        for (int i=first,j=order.length-1;i<j;i++,j--) {
            int tmp=order[i]; order[i]=order[j]; order[j]=tmp;
        }
        rebuild();
    }

    boolean filter(String value) {
        String next=value.strip().toLowerCase(Locale.ROOT);
        if (query.equals(next)) return false;
        query=next;
        latin=latinQuery(next);
        rebuild();
        return true;
    }

    private static String latinQuery(String value) {
        boolean letter=false;
        for (int i=0;i<value.length();i++) {
            char c=value.charAt(i);
            if (c>='a' && c<='z') letter=true;
            else if (c!=' ' && (c<'0' || c>'9')) return "";
        }
        return letter ? value.replace(" ","") : "";
    }

    private void rebuild() {
        size=0;
        for (int i:order) if (labels[i].contains(query)) visible[size++]=i;
        appendMatches();
    }

    boolean wantsSpelling() { return spellings==null && !latin.isEmpty(); }

    // Worker reads only the immutable labels. Null means the panel closed.
    Spelling[] build(UnaryOperator<String> romanize) {
        Spelling[] result=new Spelling[labels.length];
        for (int i=0;i<labels.length;i++) {
            if (Thread.currentThread().isInterrupted()) return null;
            String label=labels[i];
            for (int j=0;j<label.length();) {
                int c=label.codePointAt(j);
                if (Character.UnicodeScript.of(c)==Character.UnicodeScript.HAN) {
                    result[i]=Spelling.of(romanize.apply(label));
                    break;
                }
                j+=Character.charCount(c);
            }
        }
        return result;
    }

    // Back on main: never replay the query that started the worker. Append
    // aliases below exact label matches so an existing press cannot move.
    boolean accept(Spelling[] result) {
        if (spellings!=null || result==null || result.length!=labels.length) return false;
        spellings=result;
        int before=size;
        appendMatches();
        return size!=before;
    }

    private void appendMatches() {
        if (spellings==null || latin.isEmpty()) return;
        for (int i:order) {
            Spelling alias=spellings[i];
            if (alias!=null && alias.matches(latin) && !labels[i].contains(query))
                visible[size++]=i;
        }
    }

    record Spelling(String full,String initials) {
        static Spelling of(String reading) {
            String text=Normalizer.normalize(reading.toLowerCase(Locale.ROOT),Normalizer.Form.NFD);
            StringBuilder full=new StringBuilder(),initials=new StringBuilder();
            boolean start=true;
            for (int i=0;i<text.length();i++) {
                char c=text.charAt(i);
                if (Character.getType(c)==Character.NON_SPACING_MARK) continue;
                if ((c>='a' && c<='z') || (c>='0' && c<='9')) {
                    full.append(c);
                    if (start) initials.append(c);
                    start=false;
                } else start=true;
            }
            return new Spelling(full.toString(),initials.toString());
        }
        boolean matches(String text) {
            return full.contains(text) || (text.length()>=2 && initials.contains(text));
        }
    }
}
