package zechs.zplex.filter_parser;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import zechs.zplex.filter_parser.exception.InvalidFilterException;
import zechs.zplex.filter_parser.model.Filter;
import zechs.zplex.filter_parser.model.enums.Playstate;
import zechs.zplex.filter_parser.model.enums.Status;
import zechs.zplex.zplex_api.FiltersBaseListener;
import zechs.zplex.zplex_api.FiltersLexer;
import zechs.zplex.zplex_api.FiltersParser;

import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;

public class FilterExtractor {

    public static Filter parseFilters(String input) {
        if (!areParenthesesValid(input)) {
            return new Filter();
        }
        return parse(input, false);
    }

    public static Filter parseCatalogFilters(String input) {
        if (input.length() > 2048) {
            throw new InvalidFilterException("Filter expression must not exceed 2048 characters.");
        }
        return parse(input, true);
    }

    private static Filter parse(String input, boolean strict) {
        Filter result = new Filter();
        if (input.isBlank()) {
            return result;
        }

        CharStream charStream = CharStreams.fromString(input.strip().toLowerCase(Locale.ROOT));
        FiltersLexer lexer = new FiltersLexer(charStream);
        lexer.removeErrorListeners();
        CommonTokenStream tokens = new CommonTokenStream(lexer);
        FiltersParser parser = new FiltersParser(tokens);
        parser.removeErrorListeners();
        if (strict) {
            lexer.addErrorListener(REJECT_SYNTAX);
            parser.addErrorListener(REJECT_SYNTAX);
        }
        ParseTree tree = parser.filters();
        if (strict && parser.getCurrentToken().getType() != Token.EOF) {
            throw new InvalidFilterException("Malformed filter expression.");
        }
        ParseTreeWalker.DEFAULT.walk(new FilterListener(result, strict), tree);
        return result;
    }

    private static final BaseErrorListener REJECT_SYNTAX = new BaseErrorListener() {
        @Override
        public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line, int column,
                                String message, RecognitionException exception) {
            throw new InvalidFilterException("Malformed filter expression.");
        }
    };

    /**
     * Checks if the input has balanced and non-nested parentheses.
     * Returns true if the parentheses are valid, false otherwise.
     */
    private static boolean areParenthesesValid(String input) {
        int openParenCount = 0;

        for (char ch : input.toCharArray()) {
            if (ch == '(') {
                openParenCount++;
                if (openParenCount > 1) {
                    return false;
                }
            } else if (ch == ')') {
                openParenCount--;
                if (openParenCount < 0) {
                    return false;
                }
            }
        }

        return openParenCount == 0;
    }

    private static class FilterListener extends FiltersBaseListener {
        private final Filter result;
        private final boolean strict;

        public FilterListener(Filter result, boolean strict) {
            this.result = result;
            this.strict = strict;
        }

        @Override
        public void exitPlaystate(FiltersParser.PlaystateContext ctx) {
            if (strict && ctx.ANY() == null && ctx.PLAYED() == null && ctx.UNPLAYED() == null) {
                throw new InvalidFilterException("Playstate requires any, played, or unplayed.");
            }
            if (ctx.ANY() != null) {
                result.setPlaystate(Playstate.ANY);
            } else if (ctx.PLAYED() != null) {
                result.setPlaystate(Playstate.PLAYED);
            } else if (ctx.UNPLAYED() != null) {
                result.setPlaystate(Playstate.UNPLAYED);
            }
        }

        @Override
        public void exitGenres(FiltersParser.GenresContext ctx) {
            addIntegers(ctx.listOfIntegers(), result::addGenre);
        }

        @Override
        public void exitParentalRatings(FiltersParser.ParentalRatingsContext ctx) {
            if (ctx.listOfParentalRatings() != null) {
                for (var rating : ctx.listOfParentalRatings().rating()) {
                    result.addParentRating(rating.ratingWord().stream().map(ParseTree::getText)
                            .collect(Collectors.joining(" ")));
                }
            }
        }

        @Override
        public void exitStudios(FiltersParser.StudiosContext ctx) {
            addIntegers(ctx.listOfIntegers(), result::addStudio);
        }

        @Override
        public void exitYears(FiltersParser.YearsContext ctx) {
            addIntegers(ctx.listOfIntegers(), result::addYears);
        }

        private static void addIntegers(FiltersParser.ListOfIntegersContext values, IntConsumer add) {
            if (values != null) {
                for (var value : values.integer()) {
                    if (value.INT() == null) {
                        continue;
                    }
                    try {
                        add.accept(Integer.parseInt(value.INT().getText()));
                    } catch (NumberFormatException exception) {
                        throw new InvalidFilterException("Filter numbers must fit a 32-bit integer.");
                    }
                }
            }
        }

        @Override
        public void exitStatus(FiltersParser.StatusContext ctx) {
            if (strict && ctx.ANY() == null && ctx.CONTINUING() == null && ctx.ENDED() == null) {
                throw new InvalidFilterException("Show status requires any, continuing, or ended.");
            }
            if (ctx.ANY() != null) {
                result.setStatus(Status.ANY);
            } else if (ctx.CONTINUING() != null) {
                result.setStatus(Status.CONTINUING);
            } else if (ctx.ENDED() != null) {
                result.setStatus(Status.ENDED);
            }
        }
    }
}