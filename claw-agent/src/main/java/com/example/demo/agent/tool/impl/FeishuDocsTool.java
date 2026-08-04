package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.feishu.FeishuMcpClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 飞书文档/知识库/云盘 Tool。
 *
 * <p>未配置飞书认证时，不暴露给 LLM。
 * {@code append_content}/{@code create_doc} 写入时，会将 Markdown 文本转为
 * {@code manage_doc_block} 所需的 {@code children} 块数组（MCP 不接受裸 {@code content}）。</p>
 */
@Slf4j
@Component
public class FeishuDocsTool implements Tool {

    private final FeishuMcpClient mcpClient;
    private final ObjectMapper objectMapper;
    private final String defaultFolderId;

    /**
     * @param mcpClient        飞书 MCP 客户端
     * @param objectMapper     JSON 构建
     * @param defaultFolderId  默认云盘文件夹（可选，配合 OAuth 后文档进个人空间）
     */
    public FeishuDocsTool(
            FeishuMcpClient mcpClient,
            ObjectMapper objectMapper,
            @Value("${feishu.docs.folder-id:}") String defaultFolderId) {
        this.mcpClient = mcpClient;
        this.objectMapper = objectMapper;
        this.defaultFolderId = defaultFolderId == null ? "" : defaultFolderId;
    }

    @Override
    public String name() { return "feishu_docs"; }

    @Override
    public String description() {
        return "飞书文档/知识库/云盘：搜索、读取、创建文档、追加内容。"
                + "用户要求写入已有文档时必须用 append_content（doc_id+content），不要只读不写。"
                + "create_doc 会创建后写入 content；append_content 向已有文档追加段落。"
                + "若文档不在个人云盘，需配置 feishu.user-access-token（OAuth 用户授权）。";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("action", Map.of(
                "type", "string",
                "enum", List.of(
                        "search_docs", "read_doc", "read_doc_md", "create_doc",
                        "append_content",
                        "list_wikis", "search_wiki", "list_wiki_nodes",
                        "create_wiki_page", "rename_wiki_page", "delete_wiki_page",
                        "list_files", "create_folder", "upload_file", "manage_file"
                ),
                "description", "操作类型"));
        props.put("keyword", Map.of("type", "string", "description", "搜索关键词"));
        props.put("doc_id", Map.of("type", "string", "description", "文档 ID 或 URL"));
        props.put("title", Map.of("type", "string", "description", "文档/页面标题"));
        props.put("content", Map.of("type", "string", "description", "文档内容（Markdown 格式）"));
        props.put("wiki_space_id", Map.of("type", "string", "description", "知识库 ID"));
        props.put("parent_node_id", Map.of("type", "string", "description", "父节点 ID"));
        props.put("node_id", Map.of("type", "string", "description", "知识库节点 ID"));
        props.put("node_token", Map.of("type", "string", "description", "节点 Token"));
        props.put("folder_id", Map.of("type", "string", "description", "云盘文件夹 ID"));
        props.put("file_path", Map.of("type", "string", "description", "本地文件路径"));
        props.put("file_type", Map.of("type", "string",
                "enum", List.of("file", "folder", "docx", "sheet", "bitable"),
                "description", "云盘资源类型（manage_file 时必填）"));
        props.put("sub_action", Map.of("type", "string",
                "enum", List.of("copy", "move", "delete"),
                "description", "云盘文件操作（manage_file 时必填）"));
        return Map.of("type", "object", "properties", props, "required", List.of("action"));
    }

    @Override
    public String execute(String input) { return execute(null, input); }

    @Override
    public String execute(String userId, String input) {
        String action = ToolJson.field(input, "action");
        if (action == null || action.isBlank()) return "错误：缺少 action";

        try {
            return switch (action) {
                case "search_docs" -> call("search_docs", args(input, "keyword"));
                case "read_doc" -> call("get_doc_blocks",
                        obj().put("document_id", field(input, "doc_id")));
                case "read_doc_md" -> call("read_doc_markdown",
                        obj().put("document_id", field(input, "doc_id")));
                case "create_doc" -> createDoc(input);
                case "append_content" -> appendContent(input);
                case "list_wikis" -> call("list_wiki_spaces", "{}");
                case "search_wiki" -> call("search_wiki", args(input, "keyword"));
                case "list_wiki_nodes" -> call("list_wiki_nodes",
                        args(input, "wiki_space_id"));
                case "create_wiki_page" -> call("create_wiki_node",
                        obj().put("space_id", field(input, "wiki_space_id"))
                                .put("parent_node_token", field(input, "parent_node_id"))
                                .put("title", field(input, "title"))
                                .put("content", field(input, "content")));
                case "rename_wiki_page" -> call("update_wiki_node",
                        obj().put("node_token", field(input, "node_token"))
                                .put("title", field(input, "title")));
                case "delete_wiki_page" -> call("delete_wiki_node",
                        args(input, "node_token"));
                case "list_files" -> call("list_files",
                        obj().put("folder_token", field(input, "folder_id")));
                case "create_folder" -> call("create_folder",
                        obj().put("name", field(input, "title"))
                                .put("folder_token", field(input, "folder_id")));
                case "upload_file" -> call("upload_drive_file",
                        obj().put("file_path", field(input, "file_path"))
                                .put("folder_token", field(input, "folder_id")));
                case "manage_file" -> call("manage_drive_file",
                        obj().put("file_token", field(input, "node_token"))
                                .put("action", field(input, "sub_action"))
                                .put("type", fileType(input)));
                default -> "错误：不支持的操作 " + action;
            };
        } catch (Exception e) {
            log.error("FeishuDocsTool 异常: {}", e.getMessage());
            return "错误：飞书文档操作失败 — " + e.getMessage();
        }
    }

    @Override
    public boolean supports(String userId, String userMessage) {
        return mcpClient.isConfigured();
    }

    /**
     * 向已有文档追加内容（Markdown → children 块）。
     *
     * @param input Tool JSON，需含 doc_id、content
     * @return MCP 返回文本；参数缺失时返回错误提示
     */
    private String appendContent(String input) {
        String docId = field(input, "doc_id");
        String content = field(input, "content");
        if (docId.isBlank()) {
            return "错误：append_content 缺少 doc_id";
        }
        if (content.isBlank()) {
            return "错误：append_content 缺少 content";
        }
        return call("manage_doc_block", buildManageDocBlockCreate(docId, content));
    }

    /**
     * 创建文档；若带 content 则再以 manage_doc_block 写入正文。
     *
     * @param input Tool JSON
     * @return 创建结果（含链接）
     */
    private String createDoc(String input) {
        String title = field(input, "title");
        String content = field(input, "content");
        String folderId = field(input, "folder_id");
        if (folderId.isBlank()) {
            folderId = defaultFolderId;
        }

        ObjectNode createArgs = obj().put("title", title);
        if (!folderId.isBlank()) {
            createArgs.put("folder_id", folderId);
        }

        String created = call("create_doc", createArgs);
        String docId = extractDocumentId(created);

        String writeResult = null;
        if (!content.isBlank() && docId != null) {
            writeResult = call("manage_doc_block", buildManageDocBlockCreate(docId, content));
        }

        String link = docId != null ? "https://www.feishu.cn/docx/" + docId : "";
        StringBuilder sb = new StringBuilder("SUCCESS: 已创建飞书文档「").append(title).append("」");
        if (!link.isBlank()) {
            sb.append("\n🔗 ").append(link);
        }
        sb.append("\n").append(created);
        if (writeResult != null) {
            sb.append("\n写入正文: ").append(writeResult);
        }
        if (!mcpClient.hasUserAccessToken()) {
            sb.append("\n⚠️ 未配置用户 OAuth（feishu.user-access-token），文档可能在应用/机器人名下，"
                    + "你的个人云文档里可能看不到。请运行 npx feishu-user-plugin oauth 后重启服务。");
        }
        return sb.toString();
    }

    /**
     * 构建 manage_doc_block action=create 参数。
     *
     * <p>MCP 要求 {@code document_id}/{@code parent_block_id}/{@code children}，
     * 不接受裸 {@code content}/{@code doc_id}。</p>
     *
     * @param documentId 文档 ID
     * @param content    Markdown/纯文本
     * @return MCP 参数节点
     */
    private ObjectNode buildManageDocBlockCreate(String documentId, String content) {
        ObjectNode args = obj()
                .put("action", "create")
                .put("document_id", documentId)
                .put("parent_block_id", documentId);
        args.set("children", contentToChildren(content));
        return args;
    }

    /**
     * 将文本按行转为飞书文档块数组（标题/列表/正文的简易映射）。
     *
     * @param content Markdown 或纯文本
     * @return children 数组
     */
    private ArrayNode contentToChildren(String content) {
        ArrayNode children = objectMapper.createArrayNode();
        String normalized = content.replace("\r\n", "\n").replace('\r', '\n');
        for (String rawLine : normalized.split("\n", -1)) {
            String line = rawLine.stripTrailing();
            if (line.isBlank()) {
                continue;
            }
            children.add(lineToBlock(line.stripLeading()));
        }
        if (children.isEmpty()) {
            children.add(textBlock(2, "text", content.trim()));
        }
        return children;
    }

    /**
     * 单行文本 → 飞书 block。
     *
     * @param line 非空行
     * @return block 节点
     */
    private ObjectNode lineToBlock(String line) {
        if (line.startsWith("###### ")) {
            return textBlock(8, "heading6", line.substring(7).trim());
        }
        if (line.startsWith("##### ")) {
            return textBlock(7, "heading5", line.substring(6).trim());
        }
        if (line.startsWith("#### ")) {
            return textBlock(6, "heading4", line.substring(5).trim());
        }
        if (line.startsWith("### ")) {
            return textBlock(5, "heading3", line.substring(4).trim());
        }
        if (line.startsWith("## ")) {
            return textBlock(4, "heading2", line.substring(3).trim());
        }
        if (line.startsWith("# ")) {
            return textBlock(3, "heading1", line.substring(2).trim());
        }
        if (line.startsWith("- ") || line.startsWith("* ")) {
            return textBlock(12, "bullet", line.substring(2).trim());
        }
        java.util.regex.Matcher ordered = java.util.regex.Pattern
                .compile("^\\d+[.)、]\\s+(.+)$")
                .matcher(line);
        if (ordered.matches()) {
            return textBlock(13, "ordered", ordered.group(1).trim());
        }
        return textBlock(2, "text", line);
    }

    /**
     * 构建带 text_run 的文档块。
     *
     * @param blockType 飞书 block_type
     * @param fieldName 内容字段名（text / heading1 / bullet 等）
     * @param text      文本
     * @return block 节点
     */
    private ObjectNode textBlock(int blockType, String fieldName, String text) {
        ObjectNode textRun = obj();
        textRun.putObject("text_run").put("content", text == null ? "" : text);

        ObjectNode elementsHolder = obj();
        elementsHolder.putArray("elements").add(textRun);

        ObjectNode block = obj().put("block_type", blockType);
        block.set(fieldName, elementsHolder);
        return block;
    }

    private String extractDocumentId(String mcpResult) {
        if (mcpResult == null || mcpResult.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(mcpResult);
            JsonNode id = root.at("/document/document_id");
            if (id.isMissingNode() || id.asText().isBlank()) {
                id = root.get("document_id");
            }
            if (id != null && !id.asText().isBlank()) {
                return id.asText();
            }
        } catch (Exception ignored) {
            // 非 JSON，尝试从文本中提取 token
        }
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("[A-Za-z0-9]{20,}")
                .matcher(mcpResult);
        return m.find() ? m.group() : null;
    }

    private String call(String tool, String args) {
        String result = mcpClient.callTool(tool, args);
        return result != null ? result : "（无返回内容）";
    }

    private String call(String tool, ObjectNode args) {
        return call(tool, args.toString());
    }

    private String args(String input, String... fields) {
        ObjectNode o = objectMapper.createObjectNode();
        for (String f : fields) o.put(f, field(input, f));
        return o.toString();
    }

    private ObjectNode obj() { return objectMapper.createObjectNode(); }

    private String field(String input, String name) {
        return ToolJson.field(input, name, "");
    }

    private static String fileType(String input) {
        String type = ToolJson.field(input, "file_type", "");
        return type.isBlank() ? "file" : type;
    }
}
