# babashka skills

Agent skills for [babashka](https://babashka.org). The `babashka` skill lists the libraries bb includes and corrects outdated advice, such as using a pod to parse HTML.

## Install

In Claude Code:

```text
/plugin marketplace add babashka/babashka-skills
/plugin install babashka@babashka
```

From a shell:

```shell
claude plugin install babashka --marketplace babashka/babashka-skills
```

Updates do not install on their own. To get the latest skill, run `/plugin marketplace update babashka` in Claude Code, or from a shell:

```shell
claude plugin update babashka@babashka
```

## Finding gaps in the skill

Your own Claude Code sessions show what the skill still misses. With the skill installed, paste this prompt into Claude Code:

```text
With the babashka skill installed, scan my Claude Code sessions in ~/.claude/projects for babashka work. Find bb errors like "Unable to resolve classname", hand-written code for things bb includes, pods for things bb includes, and places where I corrected you about what bb can do. For each, say whether the babashka skill would have prevented it. For the ones it would not, propose one line for SKILL.md. Do not include transcript text in the proposals.
```

Open an issue with the proposed lines. Leave your transcripts out of it.

## Testing the skill

Use `bb eval` to test a change to the skill before you publish it. It measures how often agents pick the library bb includes, with and without the skill. It does not evaluate your Clojure code.

`bb eval` runs each case in `eval/cases.edn` through `claude -p` in an empty directory and grades the script the agent writes. It needs a `claude` CLI that is logged in.

Compare a run without the skill to one with it:

```shell
bb eval --label control --model haiku
bb eval --label skill --model haiku --skill
```

Run the cases in `eval/heldout.edn` to check tasks the skill does not test directly:

```shell
bb eval --label heldout --cases heldout.edn --skill
```

Each run writes the answer, the Bash commands and the Skill calls of the agent to `eval/runs/<label>`.

Set `:files` on a case, a map from path to content, to write files to the directory before the run. Grading skips the files the agent leaves unchanged.

Set `:grade-file` on a case, a path, to grade only that file.

## Syncing library docs

The `references/` directory of the skill holds library docs at the commits pinned in `docs.edn`. Run `bb sync-docs` to write them again. It also writes the pinned shas into `SKILL.md`.

Pin the latest commit of every library, the latest release of every Maven dependency and the latest bb release in `SKILL.md` first:

```shell
bb sync-docs --bump
```

## License

MIT
