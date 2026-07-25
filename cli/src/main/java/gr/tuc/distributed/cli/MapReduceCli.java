package gr.tuc.distributed.cli;

import gr.tuc.distributed.cli.command.*;
import picocli.CommandLine.Command; // @Command tells picocli this class represents a CLI command

/**
 * Root command for the MapReduce CLI tool.
 *
 * This class itself doesn't do any work — it just acts as the top-level
 * container that picocli uses to route to the right subcommand. When the
 * user types "mr jobs", picocli sees "jobs" here and delegates to JobsCommand.
 *
 * mixinStandardHelpOptions = true automatically adds --help and --version
 * flags without us having to write any extra code.
 */
@Command(
    name = "mr",
    description = "MapReduce platform CLI",
    version = "1.0",
    mixinStandardHelpOptions = true,
    subcommands = {
        LoginCommand.class,
        LogoutCommand.class,
        RegisterCommand.class,
        WhoamiCommand.class,
        UploadCommand.class,
        SubmitCommand.class,
        RunCommand.class,      // convenience: upload + submit + watch in one go
        JobsCommand.class,
        StatusCommand.class,
        CancelCommand.class,
        ResultsCommand.class
    }
)
public class MapReduceCli {
    // picocli prints the help listing automatically when no subcommand is given
}
