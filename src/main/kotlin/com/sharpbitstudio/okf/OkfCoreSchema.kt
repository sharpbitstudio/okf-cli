package com.sharpbitstudio.okf

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.constructor.AbstractConstruct
import org.yaml.snakeyaml.constructor.Construct
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.error.YAMLException
import org.yaml.snakeyaml.nodes.Node
import org.yaml.snakeyaml.nodes.ScalarNode
import org.yaml.snakeyaml.nodes.Tag
import org.yaml.snakeyaml.resolver.Resolver
import java.util.regex.Pattern

internal data class YamlNumber(val text: String) {
    override fun toString() = text
}

// Top level, not in the resolver: `Resolver()` calls `addImplicitResolvers` before a subclass has initialized its fields.
private val NULL_FORM = Pattern.compile("~|null|Null|NULL|")
private val BOOL_FORM = Pattern.compile("true|True|TRUE|false|False|FALSE")
private val INT_FORM = Pattern.compile("[-+]?[0-9]+|0o[0-7]+|0x[0-9a-fA-F]+")
private val FLOAT_FORM = Pattern.compile(
    """[-+]?(?:\.[0-9]+|[0-9]+(?:\.[0-9]*)?)(?:[eE][-+]?[0-9]+)?|[-+]?\.(?:inf|Inf|INF)|\.(?:nan|NaN|NAN)""",
)

internal class CoreSchemaResolver : Resolver() {
    override fun addImplicitResolvers() {
        // `\u0000` stands for the empty scalar. The limits are explicit: by default a scalar over 1,024 characters is text.
        addImplicitResolver(Tag.NULL, NULL_FORM, "~nN\u0000", Int.MAX_VALUE)
        addImplicitResolver(Tag.BOOL, BOOL_FORM, "tTfF", Int.MAX_VALUE)
        addImplicitResolver(Tag.INT, INT_FORM, "-+0123456789", Int.MAX_VALUE)
        addImplicitResolver(Tag.FLOAT, FLOAT_FORM, "-+.0123456789", Int.MAX_VALUE)
    }
}

internal class CoreSchemaConstructor(options: LoaderOptions) : SafeConstructor(options) {
    init {
        yamlConstructors[Tag.NULL] = scalar(NULL_FORM) { null }
        yamlConstructors[Tag.BOOL] = scalar(BOOL_FORM) { it.equals("true", ignoreCase = true) }
        yamlConstructors[Tag.INT] = scalar(INT_FORM, ::YamlNumber)
        yamlConstructors[Tag.FLOAT] = scalar(FLOAT_FORM, ::YamlNumber)
    }

    private fun scalar(form: Pattern, value: (String) -> Any?): Construct = object : AbstractConstruct() {
        override fun construct(node: Node?): Any? {
            if (node == null) return null
            val text = (node as? ScalarNode)?.value ?: throw mismatch("not a scalar")
            if (!form.matcher(text).matches()) throw mismatch("For input string: \"$text\"")
            return value(text)
        }
    }

    // Wrapped here: SnakeYAML builds a document that is only a null outside the code that wraps other exceptions.
    private fun mismatch(reason: String) = YAMLException(IllegalArgumentException(reason))
}
