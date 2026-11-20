package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.painel.BaseDePainel;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes da spec 06 (conversas, fatos, perfil, resumo, custos e admins), de caixa-preta: HTTP por MockMvc, o
 * estado semeado direto no banco (conversas, mensagens, {@code uso}, {@code meta}, {@code historico_migrado}), nenhuma
 * rota da Evolution, da Anthropic ou da Central (a {@link BaseDePainel} confere que nada saiu). Dado sintético: jids
 * {@code 55119000000NN@s.whatsapp.net}, grupos {@code 1203630000000000NN@g.us} e {@code MEU_NUMERO=5500000000001}
 * (o {@code application-test.yml}). Perfil padrão PESSOAL; as subclasses de ATENDIMENTO usam
 * {@code @TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})}.
 *
 * <p>
 * O tempo é o {@code RelogioDeTeste} (cada teste num dia próprio, 30 dias depois do anterior, herdado da
 * {@code BaseDeSessao}); os testes de custo que dependem de bordas de dia e de mês fixam a data antes de criar o token.
 */
public abstract class BaseDeConversas extends BaseDePainel {

	public static final String MEU_NUMERO = "5500000000001";
	public static final String MEU_JID = MEU_NUMERO + "@s.whatsapp.net";
	public static final String JID_A = "5511900000001@s.whatsapp.net";
	public static final String JID_B = "5511900000002@s.whatsapp.net";
	public static final String JID_C = "5511900000003@s.whatsapp.net";
	public static final String GRUPO_A = "120363000000000001@g.us";
	public static final String GRUPO_B = "120363000000000002@g.us";
	public static final String NAO_ENCONTRADA = "Conversa não encontrado";
	public static final String MSG_JID = "jid deve ser só dígitos, <número>@s.whatsapp.net ou <id>@g.us";
	public static final String MSG_SEM_PRINCIPAL = "Não há número principal: defina a conexão principal no .env do servidor e reinicie o bot";
	public static final String MSG_SEM_DESTINO = "Defina o destino (PUT /api/conversas/{id}/destino) antes de autorizar";
	public static final String BLOCOS_IMAGEM = "[{\"type\": \"image\", \"source\": {\"type\": \"base64\"}}, {\"type\": \"text\", \"text\": \"foto\"}]";

	/** O número principal (ativo) que o teste semeia antes de cada método. */
	protected long n1;
	private Destino destinoDoPerfil;

	/** O destino de uma conversa, no formato do banco. */
	protected record Destino(String tipo, Long id, String modulo) {
	}

	@BeforeEach
	void semearNumeroPrincipal() {
		n1 = principal("teste");
		destinoDoPerfil = null;
	}

	// --- destino válido do perfil ---

	/** AGENTE ativo no PESSOAL; MODULO atendimento no ATENDIMENTO. Criado na primeira chamada. */
	protected Destino destino() {
		if (destinoDoPerfil == null) {
			destinoDoPerfil = atendimento() ? new Destino("MODULO", null, "atendimento")
					: new Destino("AGENTE", agenteTeste(), null);
		}
		return destinoDoPerfil;
	}

	/** O agente "Agente Teste": o que o teste já criou ou um novo (o nome é único). */
	private long agenteTeste() {
		return jdbc.sql("SELECT id FROM agente WHERE nome = 'Agente Teste'").query(Long.class).optional()
			.orElseGet(() -> agente("Agente Teste"));
	}

	/** Corpo de {@code POST /api/conversas} com o destino válido do perfil. */
	protected Map<String, Object> corpoDeConversa(String jid) {
		var d = destino();
		return mapa("jid", jid, "destino_tipo", d.tipo(), "destino_id", d.id(), "destino_modulo", d.modulo());
	}

	/** Corpo de {@code PUT /api/conversas/{id}/destino} com o destino válido do perfil. */
	protected Map<String, Object> corpoDeDestino() {
		var d = destino();
		return mapa("tipo", d.tipo(), "id", d.id(), "modulo", d.modulo());
	}

	// --- semeadura ---

	protected void sql(String sql, Object... params) {
		jdbc.sql(sql).params(params).update();
	}

	protected static String tipoDoJid(String jid) {
		return jid.endsWith("@g.us") ? "grupo" : "individual";
	}

	/** Conversa com o destino válido do perfil, autorizada ou não. */
	protected long novaConversa(long numeroId, String jid, int autorizada) {
		var d = destino();
		sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, criada_em) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?, '2026-10-01T00:00:00')", numeroId, jid, tipoDoJid(jid), d.tipo(), d.id(),
				d.modulo(), autorizada);
		return idDaConversa(numeroId, jid);
	}

	protected long novaConversa(String jid) {
		return novaConversa(n1, jid, 1);
	}

	/** Conversa pendente: sem destino, não autorizada (o que o webhook registra). */
	protected long pendente(long numeroId, String jid, String apelido) {
		sql("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, autorizada, criada_em) "
				+ "VALUES (?, ?, ?, ?, 0, '2026-10-01T00:00:00')", numeroId, jid, apelido, tipoDoJid(jid));
		return idDaConversa(numeroId, jid);
	}

	protected long idDaConversa(long numeroId, String jid) {
		return jdbc.sql("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?").params(numeroId, jid).query(Long.class)
			.single();
	}

	protected Map<String, Object> conversaNoBanco(long id) {
		return linhaDe("SELECT * FROM conversa WHERE id = ?", id);
	}

	protected long contarConversas() {
		return contar("SELECT count(*) FROM conversa");
	}

	/** Mensagem da conversa (o jid vem dela); devolve o id. */
	protected long mensagem(long conversaId, String papel, String conteudo, String criadoEm) {
		sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) "
				+ "VALUES (?, (SELECT jid FROM conversa WHERE id = ?), ?, ?, ?)", conversaId, conversaId, papel, conteudo,
				criadoEm);
		return jdbc.sql("SELECT max(id) FROM mensagem").query(Long.class).single();
	}

	protected long mensagem(long conversaId, String papel, String conteudo) {
		return mensagem(conversaId, papel, conteudo, "2026-10-01T09:00:00");
	}

	protected void uso(String jid, Long conversaId, Long agenteId, String modelo, double custo, String criadoEm) {
		uso(jid, conversaId, agenteId, modelo, custo, criadoEm, 0, 0, 0, 0, 0);
	}

	protected void uso(String jid, Long conversaId, Long agenteId, String modelo, double custo, String criadoEm, int entrada,
			int saida, int cacheLido, int cacheGravado, int buscas) {
		sql("INSERT INTO uso (jid, agente_id, modelo, tipo, tokens_entrada, tokens_cache_lido, tokens_cache_gravado, "
				+ "tokens_saida, buscas_web, custo_usd, criado_em, conversa_id) VALUES (?, ?, ?, 'resposta', ?, ?, ?, ?, ?, ?, ?, ?)",
				jid, agenteId, modelo, entrada, cacheLido, cacheGravado, saida, buscas, custo, criadoEm, conversaId);
	}

	protected long fato(long conversaId, String texto, String origem) {
		sql("INSERT INTO fato (conversa_id, jid, texto, origem, criado_em) "
				+ "VALUES (?, (SELECT jid FROM conversa WHERE id = ?), ?, ?, '2026-10-01T08:00:00')", conversaId, conversaId,
				texto, origem);
		return jdbc.sql("SELECT max(id) FROM fato").query(Long.class).single();
	}

	protected void perfilDe(long conversaId, String conteudoMd) {
		sql("INSERT INTO perfil (conversa_id, jid, conteudo_md, atualizado_em) "
				+ "VALUES (?, (SELECT jid FROM conversa WHERE id = ?), ?, '2026-10-01T08:00:00')", conversaId, conversaId,
				conteudoMd);
	}

	protected void meta(String chave, String valor) {
		sql("INSERT OR REPLACE INTO meta (chave, valor) VALUES (?, ?)", chave, valor);
	}

	/** A tabela opcional que a migração do Python deixa: o histórico antigo de MEU_NUMERO (lista de mensagens em JSON). */
	protected void historicoMigrado(String remetente, String mensagensJson) {
		sql("CREATE TABLE IF NOT EXISTS historico_migrado (remetente TEXT PRIMARY KEY, mensagens TEXT NOT NULL, "
				+ "novas INTEGER NOT NULL DEFAULT 0)");
		sql("INSERT OR REPLACE INTO historico_migrado (remetente, mensagens, novas) VALUES (?, ?, 0)", remetente,
				mensagensJson);
	}

	// --- tempo ---

	protected LocalDate hoje() {
		return LocalDate.now(relogio);
	}

	protected String dia(int diasAtras) {
		return hoje().minusDays(diasAtras).toString();
	}

	// --- pedidos e respostas ---

	protected static String url(long id, String sufixo) {
		return "/api/conversas/" + id + sufixo;
	}

	protected static String url(long id) {
		return url(id, "");
	}

	protected MvcResult leitura(String url) {
		return obter(url, tokenDoDono());
	}

	protected static JsonNode ok(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	protected static JsonNode ok(MvcResult r, int status) {
		assertThat(status(r)).as(texto(r)).isEqualTo(status);
		return corpo(r);
	}

	/** O corpo sem espaço ao redor de {@code :} e {@code ,}, para conferir o texto cru dos números (o repr do Python). */
	protected static String compacto(MvcResult r) {
		return texto(r).replaceAll("\\s*([:,])\\s*", "$1");
	}

	protected static List<Long> idsDe(JsonNode lista) {
		var ids = new ArrayList<Long>();
		lista.forEach(c -> ids.add(c.get("id").asLong()));
		return ids;
	}

	protected static List<String> jidsDe(JsonNode lista) {
		var jids = new ArrayList<String>();
		lista.forEach(c -> jids.add(c.get("jid").asString()));
		return jids;
	}

	/** As chaves do detalhe de uma conversa, na ordem do Python (c.* sem resumo, depois as calculadas). */
	protected static final List<String> CHAVES_DA_LISTA = List.of("id", "numero_id", "jid", "apelido", "tipo_jid",
			"destino_tipo", "destino_id", "destino_modulo", "autorizada", "responder_sempre", "contexto_desde_id",
			"extraido_ate_id", "criada_em", "ultima_mensagem_em", "limite_diario_usd", "limite_avisado_em",
			"janela_desde_id", "resumo_atualizado_em", "resumo_versao", "numero_apelido", "destino_nome");

	protected static final List<String> CHAVES_DO_DETALHE;

	static {
		var chaves = new ArrayList<>(CHAVES_DA_LISTA);
		chaves.add("custo_hoje");
		chaves.add("custo_mes");
		CHAVES_DO_DETALHE = List.copyOf(chaves);
	}
}
