using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Text;

namespace NewEarthUpdater
{
    /// <summary>一个 JAR 里声明的模组号和版本号。只读 @Mod，不看文件名和 mcmod.info，那两处都可能写错。</summary>
    sealed class ModJar
    {
        const string Marker = "Lnet/minecraftforge/fml/common/Mod;";

        /// <summary>键是模组号，值是版本号，没写版本时为 null。</summary>
        public readonly Dictionary<string, string> Mods = Names.Map<string>();
        public readonly HashSet<string> Entries = new HashSet<string>();

        public static ModJar Read(string path)
        {
            var result = new ModJar();
            using (var jar = ZipFile.OpenRead(path))
                foreach (var entry in jar.Entries)
                {
                    result.Entries.Add(entry.FullName);
                    if (!entry.FullName.EndsWith(".class", StringComparison.Ordinal)) continue;
                    using (var source = entry.Open())
                    using (var buffer = new MemoryStream())
                    {
                        source.CopyTo(buffer);
                        var data = buffer.ToArray();
                        if (Encoding.GetEncoding(28591).GetString(data).IndexOf(Marker, StringComparison.Ordinal) < 0) continue;
                        try { new ClassFile(data).AddMods(result.Mods); }
                        catch (IndexOutOfRangeException) { }
                        catch (ArgumentException) { }
                        catch (InvalidDataException) { }
                    }
                }
            return result;
        }

        /// <summary>只解析到类级注解为止。读不懂的类当作没有声明。</summary>
        sealed class ClassFile
        {
            readonly byte[] data;
            readonly Dictionary<int, string> texts = new Dictionary<int, string>();
            readonly int body;

            public ClassFile(byte[] data)
            {
                this.data = data;
                if (Length(0) != unchecked((int)0xCAFEBABE)) throw new InvalidDataException();
                var at = 10;
                var count = Short(8);
                for (var index = 1; index < count; index++)
                {
                    var tag = data[at++];
                    switch (tag)
                    {
                        case 1:
                            texts[index] = Encoding.UTF8.GetString(data, at + 2, Short(at));
                            at += 2 + Short(at);
                            break;
                        case 5: case 6: at += 8; index++; break; // long 和 double 占两个编号
                        case 7: case 8: case 16: case 19: case 20: at += 2; break;
                        case 15: at += 3; break;
                        case 3: case 4: case 9: case 10: case 11: case 12: case 17: case 18: at += 4; break;
                        default: throw new InvalidDataException();
                    }
                }
                body = at;
            }

            int Short(int at) { return data[at] << 8 | data[at + 1]; }

            int Length(int at) { return Short(at) << 16 | Short(at + 2); }

            string Name(int at)
            {
                string text;
                return texts.TryGetValue(Short(at), out text) ? text : null;
            }

            /// <summary>跳过一组属性，返回其后的位置。found 不为空时记下类级注解的位置。</summary>
            int Attributes(int at, List<int> found)
            {
                var count = Short(at);
                at += 2;
                while (count-- > 0)
                {
                    var length = Length(at + 2);
                    if (length < 0) throw new InvalidDataException();
                    if (found != null && Name(at) == "RuntimeVisibleAnnotations") found.Add(at + 6);
                    at += 6 + length;
                }
                return at;
            }

            int Value(int at, out string text)
            {
                text = null;
                var tag = (char)data[at++];
                if (tag == 'e') return at + 4;
                if (tag == '@') return Annotation(at, null);
                if (tag == '[')
                {
                    var count = Short(at);
                    at += 2;
                    string inner;
                    while (count-- > 0) at = Value(at, out inner);
                    return at;
                }
                if (tag == 's') text = Name(at);
                return at + 2;
            }

            int Annotation(int at, Dictionary<string, string> values)
            {
                var count = Short(at + 2);
                at += 4;
                while (count-- > 0)
                {
                    var name = Name(at);
                    string text;
                    at = Value(at + 2, out text);
                    if (values != null && name != null) values[name] = text;
                }
                return at;
            }

            public void AddMods(Dictionary<string, string> mods)
            {
                var at = body + 6;
                at += 2 + 2 * Short(at);
                for (var kind = 0; kind < 2; kind++) // 字段和方法
                {
                    var count = Short(at);
                    at += 2;
                    while (count-- > 0) at = Attributes(at + 6, null);
                }
                var found = new List<int>();
                Attributes(at, found);
                foreach (var start in found)
                {
                    var count = Short(start);
                    var next = start + 2;
                    while (count-- > 0)
                    {
                        var type = Name(next);
                        var values = new Dictionary<string, string>();
                        next = Annotation(next, values);
                        string id, version;
                        if (type != Marker || !values.TryGetValue("modid", out id) || string.IsNullOrEmpty(id)) continue;
                        values.TryGetValue("version", out version);
                        mods[id] = string.IsNullOrEmpty(version) ? null : version;
                    }
                }
            }
        }
    }
}
