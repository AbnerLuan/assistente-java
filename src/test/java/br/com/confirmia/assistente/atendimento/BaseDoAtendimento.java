package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.canal.BaseComEvolution;
import br.com.confirmia.assistente.historico.ExibicaoDeMensagem;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * Base dos testes da spec 12a (ATENDIMENTO sem provedor). Profile test, assistente.perfil=ATENDIMENTO, dois números
 * atend-a / atend-b com telefone gravado, Evolution SEMPRE a EvolutionFalsa no loopback e a Anthropic falsa só como SENTINELA:
 * todo teste termina com ZERO pedidos a ela (CA12.1, como o assert claude.chamadas == [] do Python). O "provedor configurado"
 * vem da {@link EmpresaDeTeste} (padrão: configurado); a escolha real do provedor (empresa) fica como no Python sem endpoint.
 *
 * <p>
 * Telefones sintéticos 55000000000NN; o telefone brasileiro com DDD (nono dígito) é montado sem o sufixo de JID no mesmo
 * literal.
 */
@ActiveProfiles("test")
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
@Import(BaseDoAtendimento.Duplos.class)
public abstract class BaseDoAtendimento extends BaseComEvolution {

	@TestConfiguration
	public static class Duplos {

		/** Sem {@code teste.empresa-real=true} (a 13a), a empresa é a EmpresaDeTeste; com ela, é a EmpresaDoAtendimentoReal. */
		@Bean
		@Primary
		@ConditionalOnProperty(prefix = "teste", name = "empresa-real", havingValue = "false", matchIfMissing = true)
		EmpresaDeTeste empresaDeTeste() {
			return new EmpresaDeTeste();
		}
	}

	@DynamicPropertySource
	static void falsasDoAtendimento(DynamicPropertyRegistry registro) {
		registro.add("assistente.anthropic.url", PonteDasFalsas::anthropicUrl);
		registro.add("assistente.anthropic-api-key", PonteDasFalsas::anthropicChave);
		registro.add("assistente.transcritor.url", PonteDasFalsas::transcritorUrl);
	}

	public static final String SUFIXO = "@s.whatsapp.net";
	public static final String A_TEL = "5500000000021";
	public static final String B_TEL = "5500000000022";
	public static final String A_JID = A_TEL + SUFIXO;
	public static final String B_JID = B_TEL + SUFIXO;
	/** Cliente brasileiro com nono dígito: 42 99999-0001. */
	public static final String CLI_TEL = "5542999990001";
	public static final String CLI = CLI_TEL + SUFIXO;
	public static final String CLI2 = "5542999990002" + SUFIXO;
	public static final String CLI3 = "5542999990003" + SUFIXO;
	public static final String GRUPO_INTERNO = "120363000000000001@g.us";
	public static final String SEGREDO_SENTINELA = "SEGREDO-SENTINELA-12A";

	@Autowired
	protected ConfigDoAtendimento configs;
	@Autowired
	protected EstadoDaConversa estado;
	@Autowired
	protected BloqueiosDeContato bloqueios;
	@Autowired
	protected Modos modos;
	@Autowired
	protected HorarioComercial horario;
	@Autowired
	protected ComandosDoAtendente comandos;
	@Autowired
	protected Transferencias transferencias;
	@Autowired
	protected Realertas realertas;
	@Autowired
	protected Retencao retencao;
	@Autowired
	protected EscolhaDoProvedor provedor;
	/** Nulo nas classes da 13a (teste.empresa-real=true): lá a empresa é a EmpresaDoAtendimentoReal contra a EmpresaFalsa/GatewayFalso. */
	@Autowired(required = false)
	protected EmpresaDeTeste empresa;

	protected long numA;
	protected long numB;

	@BeforeEach
	void prepararAtendimento() {
		assertThat(System.getenv("ANTHROPIC_API_KEY")).as("ANTHROPIC_API_KEY no ambiente vence a chave sintética").isNull();
		assertThat(System.getenv("ATENDIMENTO_LLM_URL")).as("a 12a nunca lê o endpoint da empresa").isNull();
		assertThat(java.net.URI.create(PonteDasFalsas.anthropicUrl()).getHost()).isEqualTo("127.0.0.1");
		PonteDasFalsas.anthropicZerar();
		PonteDasFalsas.transcritorZerar();
		if (empresa != null) {
			empresa.configurado = true;
			empresa.gateway = false;
		}
		numA = semearNumero("atend-a", "João - Vendas", 0, 1, "conectado", A_TEL, null);
		numB = semearNumero("atend-b", "Maria - Suporte", 0, 1, "conectado", B_TEL, null);
		evo.instancia("atend-a", "open", A_JID);
		evo.instancia("atend-b", "open", B_JID);
	}

	@AfterEach
	void conferirSentinela() {
		if (!anthropicPermitida()) {
			assertThat(PonteDasFalsas.anthropicPedidos()).as("CA12.1: sem a nuvem, nunca se pede nada à Anthropic").isZero();
		}
		for (var e : todosOsEnvios()) {
			assertThat(e.instancia()).as("todo sendText é por uma instância atend-*").startsWith("atend-");
		}
		String tudo = log == null ? "" : log.tudo();
		assertThat(tudo).as("segredo no log").doesNotContain(SEGREDO_SENTINELA).doesNotContain(PonteDasFalsas.anthropicChave());
		for (var p : evo.pedidos()) {
			assertThat(p.corpo() == null ? "" : p.corpo()).doesNotContain(SEGREDO_SENTINELA);
		}
	}

	/** A 12b liga a nuvem nas classes que a usam: só nelas a Anthropic falsa pode receber pedidos. */
	protected boolean anthropicPermitida() {
		return false;
	}

	// --- webhook ---

	protected void clienteDiz(String texto) {
		postar("atend-a", msg(CLI).texto(texto));
	}

	protected void clienteDiz(String jid, String instancia, Msg m) {
		postar(instancia, m);
	}

	protected Msg doCliente(String texto) {
		return msg(CLI).texto(texto);
	}

	protected void atendenteDiz(String texto) {
		postar("atend-a", msg(CLI).deMim().texto(texto).push("Atendente Zé"));
	}

	protected void atendenteDiz(String jid, String instancia, String texto) {
		postar(instancia, msg(jid).deMim().texto(texto).push("Atendente Zé"));
	}

	/** Espera o processamento em segundo plano assentar: nenhum lock aberto e uma folga. */
	protected void assentar() {
		dormir(250);
		esperarAte(() -> locks.quantos() == 0, 15);
		dormir(150);
		esperarAte(() -> locks.quantos() == 0, 15);
	}

	/** Uma sentinela do cliente numa conversa à parte, para provar que o que veio antes já foi tratado. */
	protected void aquietarAtendimento() {
		String sentinela = "5500000000098" + SUFIXO;
		// Número à parte (ativo, comum, fora de numA/numB): a sentinela não depende do estado do atend-a (inativo, comandos)
		// e a conversa dela some ao fim, para os testes poderem afirmar "nada no banco" sem enfraquecer a asserção.
		if (jdbc.sql("SELECT count(*) FROM numero WHERE instancia = 'atend-s'").query(Long.class).single() == 0) {
			semearNumero("atend-s", "Sentinela", 0, 1, "conectado", "5500000000023", null);
			evo.instancia("atend-s", "open", "5500000000023" + SUFIXO);
		}
		long antes = contar("mensagem", "jid = ?", sentinela);
		postar("atend-s", msg(sentinela).texto("sentinela"));
		esperarAte(() -> contar("mensagem", "jid = ?", sentinela) > antes, 15);
		assentar();
		jdbc.sql("DELETE FROM conversa WHERE jid = ?").param(sentinela).update();
	}

	/** O texto que o bot respondeu no chat consigo mesmo (envio novo à Evolution falsa). */
	protected String comando(String texto) {
		int antes = envios().size();
		postar("atend-a", msg(A_JID).deMim().texto(texto).push("Eu"));
		esperarEnvios(antes + 1);
		return envios().get(antes).text();
	}

	/** Comando que não deve ter resposta. */
	protected void comandoSemResposta(String instancia, String jid, Msg m) {
		int antes = envios().size();
		postar(instancia, m);
		aquietarAtendimento();
		assertThat(envios().size()).isEqualTo(antes);
	}

	protected void esperarMensagens(long numeroId, String jid, int n) {
		esperarAte(() -> mensagensDe(numeroId, jid).size() >= n, 15);
	}

	protected int totalDeConversas() {
		return contar("conversa", "numero_id IN (?, ?)", numA, numB);
	}

	// --- dados ---

	protected void config(long numeroId, Object... paresColunaValor) {
		var campos = new LinkedHashMap<String, Object>();
		for (int i = 0; i < paresColunaValor.length; i += 2) {
			campos.put((String) paresColunaValor[i], paresColunaValor[i + 1]);
		}
		// Spec I, I4 (D7): nos modos reais a IA só responde com "Serviços e preços" na base; um teste que passou ou gravou a sua base antes não é tocado; quem quer a base vazia passa "ia_base" null
		Object modo = campos.get("modo");
		if (modo != null && !"sombra".equals(modo) && !"desligado".equals(modo) && !campos.containsKey("ia_base")
				&& configs.config(numeroId).iaBase() == null) {
			campos.put("ia_base", BASE_COM_SERVICOS);
		}
		configs.atualizarConfig(numeroId, campos);
	}

	protected static final String BASE_COM_SERVICOS = "## Serviços e preços\nLimpeza de pele: R$ 150";

	protected Long conversaId(long numeroId, String jid) {
		return jdbc.sql("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?").params(numeroId, jid).query(Long.class)
				.optional().orElse(null);
	}

	protected String estadoDe(long numeroId, String jid) {
		Long c = conversaId(numeroId, jid);
		return c == null ? null : jdbc.sql("SELECT estado FROM atendimento_conversa WHERE conversa_id = ?").param(c)
				.query(String.class).optional().orElse(null);
	}

	protected Map<String, Object> linhaDe(long conversaId) {
		return jdbc.sql("SELECT * FROM atendimento_conversa WHERE conversa_id = ?").param(conversaId).query().listOfRows()
				.stream().findFirst().orElse(null);
	}

	protected List<Map<String, Object>> eventos(long conversaId) {
		return jdbc.sql("SELECT * FROM atendimento_evento WHERE conversa_id = ? ORDER BY id").param(conversaId).query().listOfRows();
	}

	protected List<Map<String, Object>> mensagensDe(long numeroId, String jid) {
		Long c = conversaId(numeroId, jid);
		return c == null ? List.of() : jdbc.sql("SELECT * FROM mensagem WHERE conversa_id = ? ORDER BY id").param(c).query()
				.listOfRows();
	}

	protected List<String> papeis(long numeroId, String jid) {
		return mensagensDe(numeroId, jid).stream().map(m -> (String) m.get("papel")).toList();
	}

	/** O texto como o painel mostra (agentes.para_exibicao do Python). */
	protected static String exibido(Map<String, Object> mensagem) {
		return ExibicaoDeMensagem.paraExibicao((String) mensagem.get("conteudo"), (String) mensagem.get("papel"), false)
				.texto();
	}

	protected static String tipoExibido(Map<String, Object> mensagem) {
		return ExibicaoDeMensagem.paraExibicao((String) mensagem.get("conteudo"), (String) mensagem.get("papel"), false)
				.tipo();
	}

	protected static long num(Object valor) {
		return valor == null ? 0 : ((Number) valor).longValue();
	}

	/** Conversa do módulo semeada direto (destino MODULO/atendimento, autorizada) com a linha de estado. */
	protected long semearConversa(long numeroId, String jid, String apelido, String estadoInicial) {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, "
				+ "criada_em) VALUES (?, ?, ?, 'individual', 'MODULO', NULL, 'atendimento', 1, '2026-10-01T00:00:00')")
				.params(numeroId, jid, apelido).update();
		long id = conversaId(numeroId, jid);
		jdbc.sql("INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (?, ?, '2026-10-01T00:00:00')")
				.params(id, estadoInicial).update();
		return id;
	}

	protected void semearMensagem(long conversaId, String papel, String conteudo, String criadoEm) {
		jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (?, (SELECT jid FROM conversa WHERE "
				+ "id = ?), ?, ?, ?)").params(conversaId, conversaId, papel, conteudo, criadoEm).update();
	}

	protected void semearPedido(long conversaId, String pedidoId, String modo, String iniciadoEm, String concluidoEm,
			String respostaAtendente, String erro) {
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, concluido_em, resposta_atendente, "
				+ "erro) VALUES (?, ?, ?, ?, ?, ?, ?)").params(pedidoId, conversaId, modo, iniciadoEm, concluidoEm,
						respostaAtendente, erro)
				.update();
	}

	protected void semearEvento(long conversaId, String tipo, String de, String para, String origem, String dados, String em) {
		jdbc.sql("INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) VALUES "
				+ "(?, ?, ?, ?, ?, ?, ?)").params(conversaId, tipo, de, para, origem, dados, em).update();
	}

	protected void aguardando(long conversaId, String desde, String motivo, int alertas) {
		jdbc.sql("UPDATE atendimento_conversa SET estado = 'humano', aguardando_humano_desde = ?, motivo_transferencia = ?, "
				+ "alertas_enviados = ? WHERE conversa_id = ?").params(desde, motivo, alertas, conversaId).update();
	}

	/** estado.linha(...) devolvendo a linha ou null, com ou sem Optional. */
	protected EstadoDaConversa.LinhaDeEstado linhaDeEstado(long conversaId) {
		Object o = estado.linha(conversaId);
		if (o instanceof Optional<?> op) {
			o = op.orElse(null);
		}
		return (EstadoDaConversa.LinhaDeEstado) o;
	}

	/** O resultado de uma chamada que pode devolver null ou Optional. */
	protected static Object desembrulhar(Object o) {
		return o instanceof Optional<?> op ? op.orElse(null) : o;
	}

	// --- threads reais ---

	protected <T> List<T> emParalelo(List<Callable<T>> tarefas) {
		ExecutorService pool = Executors.newFixedThreadPool(Math.max(2, tarefas.size()));
		try {
			var largada = new CountDownLatch(1);
			var futuros = new ArrayList<Future<T>>();
			for (var t : tarefas) {
				futuros.add(pool.submit(Propaga.call(() -> {
					largada.await();
					return t.call();
				})));
			}
			largada.countDown();
			var resultados = new ArrayList<T>();
			for (var f : futuros) {
				resultados.add(f.get(60, TimeUnit.SECONDS));
			}
			return resultados;
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
		finally {
			pool.shutdownNow();
		}
	}
}
