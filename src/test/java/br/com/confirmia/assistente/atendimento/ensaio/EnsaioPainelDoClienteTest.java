package br.com.confirmia.assistente.atendimento.ensaio;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Ensaio da primeira clinica, passo 8 (P1): o painel do cliente. A clinica A (a primeira) e a clinica B (um segundo cliente ficticio, criado pela mesma C1) tem cada uma
 * o seu numero, a sua conversa e o seu usuario; o cliente 1 (a instalacao) tem uma conversa com marca propria. O usuario de A ve inicio, conversas e indicadores so de A;
 * B e a instalacao nunca aparecem (RLS), e a equipe so ve o que o acesso aberto e a regra permitem.
 */
@TestPropertySource(properties = "assistente.modelo-de-nicho.local=classpath*:nichos-completos")
@Timeout(600)
class EnsaioPainelDoClienteTest extends BaseDoEnsaio {

	private static final String MARCA_A = "MARCA-DA-CLINICA-A-0001";
	private static final String MARCA_B = "MARCA-DA-CLINICA-B-0002";
	private static final String MARCA_DA_INSTALACAO = "MARCA-DA-INSTALACAO-0003";

	private Clinica a;
	private Clinica b;
	private long conversaDeA;
	private long conversaDeAPassada;
	private long conversaDeB;
	private long conversaDaInstalacao;

	@BeforeEach
	void cenario() {
		a = ate4();
		// A: Maria foi atendida pela IA; Joana foi passada para a equipe com o resumo do pre-agendamento
		pacienteEResposta(a, PACIENTE_1, "WAENSAIO-P1A", MARCA_A + " oi, quanto custa?", "Maria", Nuvem.responder("Ola! A avaliacao e gratuita."));
		conversaDeA = conversaDaClinica(a, PACIENTE_1);
		var resumo = new LinkedHashMap<String, Object>();
		resumo.put("nome", "Joana");
		resumo.put("procedimento", "limpeza de pele");
		resumo.put("preferencia_horario", "terca a tarde");
		var decisao = new LinkedHashMap<String, Object>();
		decisao.put("acao", "transferir");
		decisao.put("motivo", "pre_agendamento");
		decisao.put("mensagem_cliente", "Ja passei para a equipe.");
		decisao.put("proximo_passo", resumo);
		pacienteEResposta(a, PACIENTE_2, "WAENSAIO-P1B", "Quero marcar uma limpeza de pele", "Joana", Nuvem.decidir(decisao));
		conversaDeAPassada = conversaDaClinica(a, PACIENTE_2);
		// B: o MESMO telefone de paciente escreve para a clinica B (isolamento por conversa, nao por jid)
		b = passo1("Clinica Beta Sintetica", "bia.souza@example.com");
		passo2(b);
		passo3(b);
		passo4(b);
		pacienteEResposta(b, PACIENTE_1, "WAENSAIO-P1C", MARCA_B + " oi, tem horario?", "Maria", Nuvem.responder("Ola! Temos sim."));
		conversaDeB = conversaDaClinica(b, PACIENTE_1);
		// a instalacao (cliente 1): uma conversa com marca propria
		long c1 = semearConversa(numA, "5542999990099@s.whatsapp.net", "Contato da instalacao", "ia");
		semearMensagem(c1, "user", MARCA_DA_INSTALACAO, "2026-10-16T13:00:00");
		conversaDaInstalacao = c1;
	}

	@Test
	void passo8_o_usuario_da_clinica_ve_o_painel_no_modo_cliente_com_o_proprio_nome() {
		var r = httpGet("/api/cliente/painel", a.token);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var painel = corpo(r);
		assertThat(painel.get("modo").asString()).isEqualTo("cliente");
		assertThat(painel.get("cliente").get("nome").asString()).isEqualTo("Clinica Aurora Sintetica");
		assertThat(painel.get("responsavel").asBoolean()).isTrue();
		assertThat(painel.get("ver_como").isNull()).isTrue();
		assertThat(texto(r)).doesNotContain("Beta");
		assertThat(corpo(httpGet("/api/cliente/painel", b.token)).get("cliente").get("nome").asString()).isEqualTo("Clinica Beta Sintetica");
	}

	@Test
	void passo8_o_inicio_de_cada_clinica_so_tem_os_numeros_dela_e_nenhum_dado_de_contato() {
		var ra = httpGet("/api/cliente/inicio?dias=7", a.token);
		assertThat(status(ra)).as(texto(ra)).isEqualTo(200);
		var inicioA = corpo(ra);
		assertThat(inicioA.get("atendidas").asLong()).isEqualTo(2L);
		assertThat(inicioA.get("passadas_para_a_equipe").asLong()).isEqualTo(1L);
		assertThat(inicioA.get("esperando_agora").asLong()).isEqualTo(1L);
		var rb = httpGet("/api/cliente/inicio?dias=7", b.token);
		assertThat(status(rb)).as(texto(rb)).isEqualTo(200);
		var inicioB = corpo(rb);
		assertThat(inicioB.get("atendidas").asLong()).isEqualTo(1L);
		assertThat(inicioB.get("passadas_para_a_equipe").asLong()).isZero();
		assertThat(inicioB.get("esperando_agora").asLong()).isZero();
		for (var r : new org.springframework.test.web.servlet.MvcResult[]{ra, rb}) {
			assertThat(texto(r)).doesNotContain("@s.whatsapp.net").doesNotContain("5542999990").doesNotContain("Maria").doesNotContain("Joana")
					.doesNotContain("jid")
					.doesNotContain(MARCA_A).doesNotContain(MARCA_B).doesNotContain(MARCA_DA_INSTALACAO);
		}
		assertThat(status(httpGet("/api/cliente/inicio?dias=3", a.token))).as("so 7 ou 30").isEqualTo(422);
		assertThat(status(httpGet("/api/cliente/inicio", null))).isEqualTo(401);
		// os mesmos numeros da rota de indicadores (mesma fonte)
		var indicadores = httpGet("/api/atendimento/indicadores?dias=7", a.token);
		assertThat(status(indicadores)).as(texto(indicadores)).isEqualTo(200);
		assertThat(texto(indicadores)).doesNotContain(MARCA_B).doesNotContain(MARCA_DA_INSTALACAO);
	}

	@Test
	void passo8_as_conversas_de_a_nao_mostram_b_nem_a_instalacao_e_o_acesso_por_id_de_outro_cliente_da_404() {
		var lista = httpGet("/api/atendimento/conversas", a.token);
		assertThat(status(lista)).as(texto(lista)).isEqualTo(200);
		assertThat(lista.getResponse().getHeader("Cache-Control")).contains("no-store");
		assertThat(texto(lista)).contains("\"conversa_id\":" + conversaDeA + ",").contains("\"conversa_id\":" + conversaDeAPassada + ",")
				.doesNotContain("\"conversa_id\":" + conversaDeB + ",")
				.doesNotContain("\"conversa_id\":" + conversaDaInstalacao + ",").doesNotContain(MARCA_B).doesNotContain(MARCA_DA_INSTALACAO);
		var listaB = httpGet("/api/atendimento/conversas", b.token);
		assertThat(texto(listaB)).contains("\"conversa_id\":" + conversaDeB + ",").doesNotContain(MARCA_A).doesNotContain(MARCA_DA_INSTALACAO)
				.doesNotContain("\"conversa_id\":" + conversaDeA + ",");
		// a propria conversa abre; a de outro cliente (B ou instalacao) e 404, em detalhe, mensagens e estado
		assertThat(status(httpGet("/api/atendimento/conversas/" + conversaDeA, a.token))).isEqualTo(200);
		assertThat(texto(httpGet("/api/atendimento/conversas/" + conversaDeA + "/mensagens", a.token))).contains(MARCA_A);
		for (long alheia : new long[]{conversaDeB, conversaDaInstalacao}) {
			assertThat(status(httpGet("/api/atendimento/conversas/" + alheia, a.token))).as("detalhe " + alheia).isEqualTo(404);
			assertThat(status(httpGet("/api/atendimento/conversas/" + alheia + "/mensagens", a.token))).as("mensagens " + alheia).isEqualTo(404);
			assertThat(status(http("POST", "/api/atendimento/conversas/" + alheia + "/estado", a.token, mapa("estado", "humano")))).as("estado " + alheia)
					.isEqualTo(404);
		}
		assertThat(escalar(b.clienteId, String.class, "SELECT estado FROM atendimento_conversa WHERE conversa_id = ?", conversaDeB)).isEqualTo("ia");
		// o numero tambem: so o dela
		var numeros = httpGet("/api/numeros", a.token);
		assertThat(texto(numeros)).contains(a.instancia).doesNotContain(b.instancia).doesNotContain("atend-a");
		// a fila "Esperando voce": so a Joana, de A
		var fila = httpGet("/api/atendimento/aguardando", a.token);
		assertThat(texto(fila)).contains("\"conversa_id\":" + conversaDeAPassada + ",").doesNotContain("\"conversa_id\":" + conversaDeA + ",");
		assertThat(texto(httpGet("/api/atendimento/aguardando", b.token))).doesNotContain("\"conversa_id\":" + conversaDeAPassada + ",");
	}

	@Test
	void passo8_a_clinica_assume_e_devolve_a_conversa_dela_e_nada_muda_na_de_b() {
		var assumir = http("POST", "/api/atendimento/conversas/" + conversaDeA + "/estado", a.token, mapa("estado", "humano"));
		assertThat(status(assumir)).as(texto(assumir)).isEqualTo(200);
		assertThat(escalar(a.clienteId, String.class, "SELECT estado FROM atendimento_conversa WHERE conversa_id = ?", conversaDeA)).isEqualTo("humano");
		assertThat(status(http("POST", "/api/atendimento/conversas/" + conversaDeA + "/estado", a.token, mapa("estado", "ia")))).isEqualTo(200);
		assertThat(escalar(b.clienteId, String.class, "SELECT estado FROM atendimento_conversa WHERE conversa_id = ?", conversaDeB)).isEqualTo("ia");
	}

	@Test
	void passo8_as_funcoes_tecnicas_ficam_fechadas_para_a_clinica_mesmo_gravadas_e_as_rotas_da_equipe_tambem() {
		String config = "/api/atendimento/numeros/" + a.numeroId + "/config";
		var tecnica = httpGet(config, a.token);
		assertThat(status(tecnica)).isEqualTo(403);
		assertThat(texto(tecnica)).contains("atendimento_config");
		assertThat(status(http("PUT", config, a.token, mapa("modo", "desligado")))).isEqualTo(403);
		assertThat(status(http("PUT", "/api/atendimento/numeros/" + a.numeroId + "/retomada", a.token, mapa("ligada", true)))).isEqualTo(403);
		assertThat(status(http("POST", "/api/atendimento/numeros/" + a.numeroId + "/modelo", a.token, mapa("nicho", "estetica")))).isEqualTo(403);
		assertThat(status(httpGet("/api/logs", a.token))).isEqualTo(403);
		assertThat(status(httpGet("/api/equipe/clientes", a.token))).isEqualTo(403);
		assertThat(status(http("POST", "/api/equipe/clientes/" + b.clienteId + "/acesso", a.token, mapa("modo", "ver", "motivo", "x")))).isEqualTo(403);
		assertThat(status(http("POST", "/api/equipe/clientes/" + a.clienteId + "/aceites", a.token,
				mapa("documento", "termos-de-uso", "versao", "1", "evidencia", "x")))).isEqualTo(403);
		// token vencido ou de outra assinatura: 401
		assertThat(status(httpGet("/api/cliente/painel", a.token + "x"))).isEqualTo(401);
		assertThat(status(httpGet("/api/cliente/painel", null))).isEqualTo(401);
		// as configuracoes de A nao mudaram
		assertThat(escalar(a.clienteId, String.class, "SELECT modo FROM atendimento_config WHERE numero_id = ?", a.numeroId)).isEqualTo("ia_primeiro");
	}

	@Test
	void passo8_a_equipe_sem_acesso_nao_alcanca_o_cliente_da_clinica_e_com_acesso_ve_o_que_a_regra_permite() {
		// sem acesso, na instalacao: a conversa da clinica nao existe
		var semAcesso = http("GET", "/api/atendimento/conversas/" + conversaDeA, tokenDaEquipe(), (String) null);
		assertThat(status(semAcesso)).isEqualTo(404);
		// acesso so de leitura a A
		String ver = acessoDaEquipe(a, "ver");
		var painel = corpo(httpGet("/api/cliente/painel", ver));
		assertThat(painel.get("modo").asString()).isEqualTo("cliente");
		assertThat(painel.get("ver_como").get("modo").asString()).isEqualTo("ver");
		assertThat(texto(httpGet("/api/atendimento/conversas", ver))).contains("\"conversa_id\":" + conversaDeA + ",")
				.doesNotContain("\"conversa_id\":" + conversaDeB + ",")
				.doesNotContain(MARCA_B).doesNotContain(MARCA_DA_INSTALACAO);
		// abrir o detalhe de uma conversa em acesso grava a linha de auditoria do cliente (D17.4); a lista nao
		long antes = escalar(a.clienteId, Long.class, "SELECT count(*) FROM painel_auditoria WHERE metodo = 'GET' AND login LIKE 'equipe:%'");
		assertThat(status(httpGet("/api/atendimento/conversas/" + conversaDeA, ver))).isEqualTo(200);
		assertThat(escalar(a.clienteId, Long.class, "SELECT count(*) FROM painel_auditoria WHERE metodo = 'GET' AND login LIKE 'equipe:%'"))
				.isEqualTo(antes + 1);
		// em "ver" a escrita e recusada e nada muda; a conversa de B e de outro cliente: 404
		assertThat(status(http("POST", "/api/atendimento/conversas/" + conversaDeA + "/estado", ver, mapa("estado", "humano")))).isEqualTo(403);
		assertThat(escalar(a.clienteId, String.class, "SELECT estado FROM atendimento_conversa WHERE conversa_id = ?", conversaDeA)).isEqualTo("ia");
		assertThat(status(httpGet("/api/atendimento/conversas/" + conversaDeB, ver))).isEqualTo(404);
		// com o acesso a B, A some e B aparece
		String verB = acessoDaEquipe(b, "ver");
		assertThat(status(httpGet("/api/atendimento/conversas/" + conversaDeA, verB))).isEqualTo(404);
		assertThat(status(httpGet("/api/atendimento/conversas/" + conversaDeB, verB))).isEqualTo(200);
		// o acesso de editar muda so o cliente acessado
		String editar = acessoDaEquipe(a, "editar");
		assertThat(status(http("POST", "/api/atendimento/conversas/" + conversaDeA + "/estado", editar, mapa("estado", "humano")))).isEqualTo(200);
		assertThat(escalar(b.clienteId, String.class, "SELECT estado FROM atendimento_conversa WHERE conversa_id = ?", conversaDeB)).isEqualTo("ia");
	}

	@Test
	void passo8_rls_no_banco_cada_cliente_so_enxerga_as_proprias_linhas() {
		// o dono do schema no cliente B (RLS forcado) nao ve nada de A nem da instalacao
		assertThat(escalar(b.clienteId, Long.class, "SELECT count(*) FROM conversa")).isEqualTo(1L);
		assertThat(escalar(b.clienteId, Long.class, "SELECT count(*) FROM mensagem WHERE conteudo LIKE ?", "%" + MARCA_A + "%")).isZero();
		assertThat(escalar(b.clienteId, Long.class, "SELECT count(*) FROM mensagem WHERE conteudo LIKE ?", "%" + MARCA_DA_INSTALACAO + "%")).isZero();
		assertThat(escalar(a.clienteId, Long.class, "SELECT count(*) FROM mensagem WHERE conteudo LIKE ?", "%" + MARCA_B + "%")).isZero();
		assertThat(escalar(a.clienteId, Long.class, "SELECT count(*) FROM proximo_passo")).isEqualTo(1L);
		assertThat(escalar(b.clienteId, Long.class, "SELECT count(*) FROM proximo_passo")).isZero();
		assertThat(escalar(a.clienteId, Long.class, "SELECT count(*) FROM numero")).isEqualTo(1L);
		// a aplicacao (papel restrito) no cliente 1 so enxerga o cliente 1
		assertThat(jdbc.sql("SELECT count(*) FROM mensagem WHERE conteudo LIKE ?").param("%" + MARCA_A + "%").query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM mensagem WHERE conteudo LIKE ?").param("%" + MARCA_DA_INSTALACAO + "%").query(Long.class).single())
				.isEqualTo(1L);
		// o superusuario (so o teste) confirma que existem as tres
		long total;
		try (var con = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var st = con.createStatement();
				var rs = st.executeQuery("SELECT count(DISTINCT tenant_id) FROM conversa")) {
			rs.next();
			total = rs.getLong(1);
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
		assertThat(total).isEqualTo(3L);
	}

	/**
	 * LACUNA CONHECIDA (docs/pendencias.md, VR e VP "parcial ate a P"): a spec V pede que o Inicio traga {@code retomadas {enviadas, responderam}} e
	 * {@code proximos_passos {pre_agendados, marcados}}; com a P1 e a VR/VP na main, {@code NumerosDaPromessa.inicio} ainda devolve os dois como {@code null}. O
	 * servico {@code ProximosPassos.contar()} ja existe. Vermelho de proposito.
	 */
	@Test
	void passo8_LACUNA_o_inicio_deveria_trazer_proximos_passos_e_retomadas_da_clinica() {
		var inicio = corpo(httpGet("/api/cliente/inicio?dias=7", a.token));
		assertThat(inicio.get("proximos_passos").isNull()).as("proximos_passos no Inicio (hoje null)").isFalse();
		assertThat(inicio.get("proximos_passos").get("pre_agendados").asLong()).isEqualTo(1L);
		assertThat(inicio.get("retomadas").isNull()).as("retomadas no Inicio (hoje null)").isFalse();
	}

	@SuppressWarnings("unused")
	private static Map<String, Object> vazio() {
		return Map.of();
	}
}
