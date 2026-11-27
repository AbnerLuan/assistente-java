package br.com.confirmia.assistente.atendimento.ensaio;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Ensaio da primeira clinica, passo 9 (VE D12, P D17): o dado de saude que o paciente conta nao vaza em previa, log, motivo, aviso ao grupo, evento nem resumo do proximo
 * passo. A clinica (controladora dos dados) le a propria conversa inteira; quem so tem fila e indicadores nao ve nem a previa nem o motivo livre.
 */
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = "assistente.modelo-de-nicho.local=classpath*:nichos-completos")
@Timeout(300)
class EnsaioDadoDeSaudeTest extends BaseDoEnsaio {

	private static final String SAUDE = "SAUDE-T1-111";
	private static final String SAUDE_3 = "SAUDE-T3-333";
	private static final String SAUDE_4 = "SAUDE-T4-444";
	private static String falaDeSaude(String marca) {
		return "Estou gravida e tomo o remedio " + marca + ", posso fazer a limpeza de pele?";
	}

	/** Um segundo usuario da clinica so com a fila e os indicadores (a recepcao que nao le conversa); devolve o token. */
	private String usuarioSemConversas(Clinica c) {
		PostgresDeTeste.compartilhado().semearComoDono(c.clienteId,
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES ('recepcao@example.com', 'Recepcao', 'x', false, now(), now())");
		long id = escalar(c.clienteId, Long.class, "SELECT id FROM painel_usuario WHERE login = 'recepcao@example.com'");
		PostgresDeTeste.compartilhado().semearComoDono(c.clienteId,
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", 'atendimento_fila', 'ver')",
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", 'atendimento_indicadores', 'ver')");
		return tokenDoUsuario(id);
	}

	@Test
	void passo9_pergunta_de_saude_transfere_com_o_rotulo_e_o_texto_nao_vaza_em_aviso_evento_log_nem_previa(CapturedOutput saida) {
		var c = ate4();
		String recepcao = usuarioSemConversas(c);
		assertThat(pacienteEResposta(c, PACIENTE_1, "WAENSAIO-S1", falaDeSaude(SAUDE), "Maria",
				Nuvem.transferir("Pergunta de saude", "Vou pedir para a equipe te responder.")))
				.isEqualTo(1);
		long conversa = conversaDaClinica(c, PACIENTE_1);

		var estado = linhas(c.clienteId, "SELECT estado, motivo_transferencia FROM atendimento_conversa WHERE conversa_id = ?", conversa).getFirst();
		assertThat(estado).containsEntry("estado", "humano").containsEntry("motivo_transferencia", "pergunta_de_saude");
		// o paciente recebe so a passagem; o grupo recebe o rotulo e nunca o que ele contou
		assertThat(enviosDe(c.instancia, PACIENTE_1)).containsExactly("Vou pedir para a equipe te responder.");
		var aoGrupo = enviosDe(c.instancia, GRUPO_DA_CLINICA);
		assertThat(aoGrupo).hasSize(1);
		assertThat(aoGrupo.getFirst()).contains("saúde").doesNotContain(SAUDE).doesNotContain("gravida").doesNotContain("ltima mensagem");
		// nenhuma tabela de evento/resumo copia o texto do paciente; o resumo do proximo passo nem existe
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM atendimento_evento WHERE dados_json::text LIKE ?", "%" + SAUDE + "%")).isZero();
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM proximo_passo")).isZero();
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM painel_auditoria WHERE alvo::text LIKE ? OR rota LIKE ?", "%" + SAUDE + "%",
				"%" + SAUDE + "%"))
				.isZero();
		// log: nem o webhook, nem o agendador, nem a IA, nem a transferencia escrevem o texto
		// so as linhas do logger da aplicacao (o MockMvc imprime o corpo do pedido do teste, que nao e log de producao)
		String logDaAplicacao = saida.getAll().lines().filter(l -> l.matches("^[0-9]{4}-[0-9]{2}-[0-9]{2}T.*"))
				.collect(java.util.stream.Collectors.joining(" | "));
		assertThat(logDaAplicacao).isNotBlank().doesNotContain(SAUDE).doesNotContain("gravida");
		assertThat(log.tudo()).doesNotContain(SAUDE).doesNotContain("gravida");

		// a previa: quem so tem fila e indicadores nao ve texto de conversa, nem o motivo livre
		for (String rota : new String[]{"/api/atendimento/aguardando", "/api/atendimento/indicadores/sem-resposta", "/api/cliente/inicio"}) {
			var r = httpGet(rota, recepcao);
			assertThat(status(r)).as(rota).isEqualTo(200);
			assertThat(texto(r)).as(rota).doesNotContain(SAUDE).doesNotContain("gravida").doesNotContain("Vou pedir para a equipe");
		}
		assertThat(status(httpGet("/api/atendimento/conversas/" + conversa, recepcao))).isEqualTo(403);
		assertThat(status(httpGet("/api/atendimento/conversas/" + conversa + "/mensagens", recepcao))).isEqualTo(403);
		// a responsavel (com as conversas) ve a propria conversa inteira, sem cache
		var inteira = httpGet("/api/atendimento/conversas/" + conversa + "/mensagens", c.token);
		assertThat(status(inteira)).isEqualTo(200);
		assertThat(texto(inteira)).contains(SAUDE);
		assertThat(inteira.getResponse().getHeader("Cache-Control")).contains("no-store");
		assertThat(texto(httpGet("/api/atendimento/conversas/" + conversa, c.token))).contains("pergunta_de_saude");
	}

	@Test
	void passo9_pre_agendamento_de_quem_contou_saude_leva_so_nome_procedimento_e_horario() {
		var c = ate4();
		var resumo = new LinkedHashMap<String, Object>();
		resumo.put("nome", "Maria");
		resumo.put("procedimento", "limpeza de pele");
		resumo.put("preferencia_horario", "terca a tarde");
		var decisao = new LinkedHashMap<String, Object>();
		decisao.put("acao", "transferir");
		decisao.put("motivo", "pre_agendamento");
		decisao.put("mensagem_cliente", "Ja passei para a equipe.");
		decisao.put("proximo_passo", resumo);
		pacienteEResposta(c, PACIENTE_1, "WAENSAIO-S2", "Quero marcar limpeza na terca a tarde. " + falaDeSaude(SAUDE), "Maria", Nuvem.decidir(decisao));
		var aoGrupo = enviosDe(c.instancia, GRUPO_DA_CLINICA);
		assertThat(aoGrupo).hasSize(1);
		assertThat(aoGrupo.getFirst()).contains("Quer marcar: limpeza de pele").doesNotContain(SAUDE).doesNotContain("gravida");
		var linha = linhas(c.clienteId, "SELECT nome, procedimento, preferencia_horario FROM proximo_passo").getFirst();
		assertThat(linha.values().toString()).doesNotContain(SAUDE).doesNotContain("gravida");
		// o prompt que foi a IA e o unico lugar fora do banco com o texto do paciente (e o proprio dado, que a IA precisa ler)
		assertThat(PonteDasFalsas.nuvemPedidos()).hasSize(1);
	}

	@Test
	void passo9_o_motivo_livre_da_ia_nao_vira_rotulo_e_some_para_quem_nao_le_conversa() {
		var c = ate4();
		String recepcao = usuarioSemConversas(c);
		pacienteEResposta(c, PACIENTE_1, "WAENSAIO-S3", falaDeSaude(SAUDE_3), "Maria",
				Nuvem.transferir("paciente gravida usa " + SAUDE_3, "Vou pedir para a equipe te responder."));
		long conversa = conversaDaClinica(c, PACIENTE_1);
		// a recepcao (sem conversas) nao ve o motivo livre da IA (P D17.1: so o rotulo fixo)
		var fila = httpGet("/api/atendimento/aguardando", recepcao);
		assertThat(status(fila)).isEqualTo(200);
		assertThat(texto(fila)).doesNotContain(SAUDE_3).doesNotContain("gravida");
		assertThat(texto(fila)).contains("\"conversa_id\":" + conversa);
	}

	/**
	 * RISCO (nao e bug de spec, e uma decisao a tomar): quando a IA escreve um motivo livre com o que o paciente contou ("paciente gravida usa X") em vez do codigo
	 * {@code pergunta_de_saude}, o texto vai no aviso ao grupo interno do WhatsApp ("Motivo: ...") e fica em {@code atendimento_conversa.motivo_transferencia}. A D12 so
	 * impede isso pelo prompt (regras.md); nada no codigo filtra o motivo livre. Vermelho de proposito para o dono decidir se quer um filtro.
	 */
	@Test
	void passo9_RISCO_motivo_livre_com_dado_de_saude_nao_deveria_ir_ao_grupo_nem_ao_banco() {
		var c = ate4();
		pacienteEResposta(c, PACIENTE_1, "WAENSAIO-S4", falaDeSaude(SAUDE_4), "Maria",
				Nuvem.transferir("paciente gravida usa " + SAUDE_4, "Vou pedir para a equipe te responder."));
		var aoGrupo = enviosDe(c.instancia, GRUPO_DA_CLINICA);
		assertThat(aoGrupo).hasSize(1);
		assertThat(aoGrupo.getFirst()).as("aviso ao grupo do WhatsApp").doesNotContain(SAUDE_4);
		long conversa = conversaDaClinica(c, PACIENTE_1);
		assertThat(escalar(c.clienteId, String.class, "SELECT motivo_transferencia FROM atendimento_conversa WHERE conversa_id = ?", conversa))
				.as("motivo gravado")
				.doesNotContain(SAUDE_4);
	}

	@Test
	void passo9_o_evento_da_transferencia_leva_o_rotulo_generico_e_nao_o_motivo_livre() {
		var c = ate4();
		pacienteEResposta(c, PACIENTE_1, "WAENSAIO-S5", falaDeSaude(SAUDE_4), "Maria",
				Nuvem.transferir("paciente gravida usa " + SAUDE_4, "Vou pedir para a equipe te responder."));
		long conversa = conversaDaClinica(c, PACIENTE_1);
		var evento = linhas(c.clienteId,
				"SELECT dados_json::text AS dados, origem FROM atendimento_evento WHERE conversa_id = ? AND tipo = 'estado_alterado' AND para = 'humano'",
				conversa).getFirst();
		assertThat(JSON.readTree((String) evento.get("dados")).get("motivo").asString()).isEqualTo("transferencia");
		assertThat((String) evento.get("dados")).doesNotContain(SAUDE_4).doesNotContain("gravida");
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM atendimento_evento WHERE dados_json::text LIKE ?", "%" + SAUDE_4 + "%")).isZero();
	}
}
