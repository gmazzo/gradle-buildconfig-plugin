package com.github.gmazzo.buildconfig.internal

import com.github.gmazzo.buildconfig.BuildConfigType
import java.lang.reflect.GenericArrayType
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.lang.reflect.WildcardType
import kotlin.reflect.KType
import kotlin.reflect.jvm.javaType
import org.jetbrains.annotations.VisibleForTesting

private val regEx = "([^\\[\\]?]+?)(\\?)?(\\[](\\?)?)?".toRegex()

internal val String.capitalized
    get() = replaceFirstChar { it.titlecaseChar() }

@VisibleForTesting
internal fun String.parseTypename(): BuildConfigType {
    val match = regEx.matchEntire(this)
    checkNotNull(match) {
        "Class name must be of one of these formats: 'ClassName', 'ClassName?', 'ClassName[]' or 'ClassName?[]'"
    }

    val (type, nullable, array, arrayNullable) = match.destructured

    return BuildConfigType(
        className = type,
        nullable = nullable.isNotEmpty(),
        array = array.isNotEmpty(),
        arrayNullable = arrayNullable.isNotEmpty(),
    )
}

private val Type.genericName: String
    get() = when (this) {
        Boolean::class.java, Boolean::class.javaObjectType, BooleanArray::class.java -> "Boolean"
        Byte::class.java, Byte::class.javaObjectType, ByteArray::class.java -> "Byte"
        Short::class.java, Short::class.javaObjectType, ShortArray::class.java -> "Short"
        Char::class.java, Char::class.javaObjectType, CharArray::class.java -> "Char"
        Int::class.java, Int::class.javaObjectType, IntArray::class.java -> "Int"
        Long::class.java, Long::class.javaObjectType, LongArray::class.java -> "Long"
        Float::class.java, Float::class.javaObjectType, FloatArray::class.java -> "Float"
        Double::class.java, Double::class.javaObjectType, DoubleArray::class.java -> "Double"
        String::class.java -> "String"
        List::class.java -> "List"
        Set::class.java -> "Set"
        is GenericArrayType -> genericComponentType.genericName
        is ParameterizedType -> rawType.genericName
        is Class<*> -> if (isArray) componentType.genericName else name
        else -> error("Unsupported type: $this")
    }

private val Type.isNativeOrGenericArray
    get() = when (this) {
        is Class<*> -> isArray
        is GenericArrayType -> true
        else -> false
    }

internal fun nameOf(type: Type): BuildConfigType = when (type) {
    is Class<*> -> BuildConfigType(
        className = type.genericName,
        typeArguments = type.typeParameters.map {
            nameOf(checkNotNull(it.bounds.singleOrNull()) {
                "Types with complex parameters bounds are not supported: $type"
            })
        },
        nullable = false,
        array = type.isNativeOrGenericArray,
        arrayNullable = false,
    )

    is ParameterizedType -> BuildConfigType(
        className = type.rawType.genericName,
        typeArguments = type.actualTypeArguments.map { nameOf(it) },
        nullable = false,
        array = false,
        arrayNullable = false,
    )

    is GenericArrayType -> BuildConfigType(
        className = type.genericComponentType.genericName,
        typeArguments = checkNotNull(type.genericComponentType as? ParameterizedType) {
            "Unsupported type: $type"
        }.actualTypeArguments.map { nameOf(it) },
        nullable = false,
        array = true,
        arrayNullable = false,
    )

    is WildcardType -> BuildConfigType("*")

    else -> error("Unsupported type: $type")
}

internal fun nameOf(type: KType): BuildConfigType {
    val isArray = type.javaType.isNativeOrGenericArray
    val arrayItemType = type.takeIf { isArray }?.arguments?.singleOrNull()?.type

    return BuildConfigType(
        className = type.javaType.genericName,
        typeArguments = (arrayItemType ?: type).arguments.map { it.type?.let(::nameOf) ?: nameOf("*") },
        nullable = if (isArray) arrayItemType?.isMarkedNullable == true else type.isMarkedNullable,
        array = isArray,
        arrayNullable = isArray && type.isMarkedNullable,
    )
}

internal fun nameOf(className: String): BuildConfigType {
    val iterator = className.toList().listIterator()
    val nameRef = parseName(iterator, null)
    check(!iterator.hasNext()) {
        "Failed to parse '$className', input remaining: ${
            iterator.asSequence().joinToString("")
        }"
    }
    return nameRef
}

private fun parseName(
    iterator: ListIterator<Char>,
    parentParameters: MutableList<BuildConfigType>?
): BuildConfigType {
    val parameters = mutableListOf<BuildConfigType>()
    val name = buildString {
        while (iterator.hasNext()) {
            when (val ch = iterator.next()) {
                ' ' -> continue
                '<' -> {
                    parameters.add(0, parseName(iterator, parameters))
                }

                ',' -> {
                    parentParameters!!.add(0, parseName(iterator, parentParameters))
                    iterator.previous()
                }

                '>' -> break
                else -> append(ch)
            }
        }
    }

    return name.parseTypename().copy(typeArguments = parameters)
}

internal val Any?.elements: List<Any?>
    get() = when (this) {
        null -> listOf(null)
        is Array<*> -> toList()
        is ByteArray -> toList()
        is ShortArray -> toList()
        is CharArray -> toList()
        is IntArray -> toList()
        is LongArray -> toList()
        is FloatArray -> toList()
        is DoubleArray -> toList()
        is BooleanArray -> toList()
        is Collection<*> -> toList()
        is Map<*, *> -> entries.toList()
        is Pair<*, *> -> listOf(first, second)
        is Triple<*, *, *> -> listOf(first, second, third)
        else -> listOf(this)
    }

internal fun Any?.asVarArg(): Array<*> {
    val args = rawArguments()
    if (args.none { it is Char }) return args

    return Array(args.size) { index ->
        when (val arg = args[index]) {
            '\'' -> "\\'"
            '\\' -> "\\\\"
            '\n' -> "\\n"
            '\r' -> "\\r"
            '\t' -> "\\t"
            '\b' -> "\\b"
            else -> if (arg is Char && (arg.isISOControl() || arg.isSurrogate())) {
                "\\u" + arg.code.toString(16).padStart(4, '0')
            } else arg
        }
    }
}

private fun Any?.rawArguments(): Array<*> = when (this) {
    null -> emptyArray<Any>()
    is Array<*> -> this
    is ByteArray -> toTypedArray()
    is ShortArray -> toTypedArray()
    is CharArray -> toTypedArray()
    is IntArray -> toTypedArray()
    is LongArray -> toTypedArray()
    is FloatArray -> toTypedArray()
    is DoubleArray -> toTypedArray()
    is BooleanArray -> toTypedArray()
    is List<*> -> toTypedArray()
    is Iterable<*> -> toList().toTypedArray()
    is Map<*, *> -> entries.asSequence().flatMap { (k, v) -> sequenceOf(k, v) }.toList().toTypedArray()
    is Pair<*, *> -> arrayOf(first, second)
    is Triple<*, *, *> -> arrayOf(first, second, third)
    else -> arrayOf(this)
}

private val javaClassRegex = "(?<!^\\.)[^\\w.$]|(?<=^|\\.)(?=\\d)".toRegex()
internal val String.javaIdentifier get() = replace(javaClassRegex, "_")
