package br.com.confirmia.assistente.atendimento.ensaio;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

/**
 * Ensaio da primeira clinica, passo 6 (VP): proximo passo / pre-agendamento e transferencia para a equipe com a mensagem de passagem, no cliente da clinica criada
 * pela C1, com a chave do proximo passo ligada e o modelo de estetica completo aplicado.
 */
@TestPropertySource(properties = "assistente.modelo-de-nicho.local=classpath*:nichos-completos")
@Timeout(300)
class EnsaioProximoPassoETransferenciaTest extends BaseDoEnsaio {
	// ------------------------------------------------------------------ passo 6: proximo passo e transferencia

	private static Map<String, Object> decisaoDePreAgendamento() {
		var resumo = new LinkedHashMap<String, Object>();
		resumo.put("nome", "Maria");
		resumo.put("procedimento", "limpeza de pele");
		resumo.put("preferencia_horario", "terca a tarde");
		var m = new LinkedHashMap<String, Object>();
		m.put("acao", "transferir");
		m.put("motivo", "pre_agendamento");
		m.put("mensagem_cliente", "Perfeito, Maria! Ja passei para a equipe confirmar o horario.");
		m.put("proximo_passo", resumo);
		return m;
	}

	@Test
	void passo6_o_pre_agendamento_grava_o_resumo_transfere_avisa_o_grupo_e_a_reentrega_nao_duplica() {
		var c = ate4();
		String id = "WAENSAIO-VP-1";
		assertThat(pacienteEResposta(c, PACIENTE_1, id, "Quero marcar uma limpeza de pele na terca a tarde. Sou a Maria", "Maria",
				Nuvem.decidir(decisaoDePreAgendamento()))).isEqualTo(1);
		long conversa = conversaDaClinica(c, PACIENTE_1);

		var estado = linhas(c.clienteId, "SELECT estado, motivo_transferencia, aguardando_humano_desde FROM atendimento_conversa WHERE conversa_id = ?",
				conversa)
				.getFirst();
		assertThat(estado).containsEntry("estado", "humano").containsEntry("motivo_transferencia", "pre_agendamento");
		assertThat(estado.get("aguardando_humano_desde")).isNotNull();
		// a mensagem de passagem foi ao paciente, uma vez, pela instancia da clinica
		assertThat(enviosDe(c.instancia, PACIENTE_1)).containsExactly(
				escalar(c.clienteId, String.class, "SELECT mensagem_transferencia FROM atendimento_config WHERE numero_id = ?", c.numeroId));
		// o resumo, preso ao wa_msg_id da ultima mensagem do paciente (garantia 6)
		var linha = linhas(c.clienteId,
				"SELECT wa_msg_id, nome, procedimento, preferencia_horario, situacao, numero_id FROM proximo_passo WHERE conversa_id = ?", conversa).getFirst();
		String ultimaDoPaciente = escalar(c.clienteId, String.class,
				"SELECT wa_msg_id FROM mensagem WHERE conversa_id = ? AND papel = 'user' ORDER BY id DESC LIMIT 1",
				conversa);
		assertThat(ultimaDoPaciente).isEqualTo(id);
		assertThat(linha).containsEntry("wa_msg_id", id).containsEntry("nome", "Maria").containsEntry("procedimento", "limpeza de pele")
				.containsEntry("preferencia_horario", "terca a tarde").containsEntry("situacao", "pre_agendado");
		assertThat(numero(linha.get("numero_id"))).isEqualTo(c.numeroId);
		// o aviso ao grupo interno: as tres linhas, sem o que o paciente escreveu
		var aoGrupo = enviosDe(c.instancia, GRUPO_DA_CLINICA);
		assertThat(aoGrupo).hasSize(1);
		assertThat(aoGrupo.getFirst()).contains("Cliente aguardando atendimento").contains("Quer marcar: limpeza de pele\nNome: Maria\nPrefere: terca a tarde")
				.doesNotContain("ltima mensagem").doesNotContain("Quero marcar uma limpeza");

		// o detalhe da conversa, na tela da clinica, leva o resumo no evento de transferencia
		var detalhe = httpGet("/api/atendimento/conversas/" + conversa, c.token);
		assertThat(status(detalhe)).as(texto(detalhe)).isEqualTo(200);
		assertThat(texto(detalhe)).contains("proximo_passo").contains("pre_agendamento");
		assertThat(detalhe.getResponse().getHeader("Cache-Control")).contains("no-store");
		// e a fila "Esperando voce" a lista
		var fila = httpGet("/api/atendimento/aguardando", c.token);
		assertThat(status(fila)).isEqualTo(200);
		assertThat(texto(fila)).contains("\"conversa_id\":" + conversa);

		// a Evolution reentrega o mesmo evento: nada de segundo resumo, segundo aviso, segunda mensagem ou segundo pedido
		postar(c.instancia, msg(PACIENTE_1, id).texto("Quero marcar uma limpeza de pele na terca a tarde. Sou a Maria").push("Maria"));
		assentar();
		vencer();
		assertThat(rodarAgendador()).isZero();
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM proximo_passo")).isEqualTo(1L);
		assertThat(enviosDe(c.instancia, GRUPO_DA_CLINICA)).hasSize(1);
		assertThat(enviosDe(c.instancia, PACIENTE_1)).hasSize(1);
		assertThat(PonteDasFalsas.nuvemPedidos()).hasSize(1);

		// com a conversa nas maos da equipe, uma nova mensagem do paciente nao chama a IA
		pacienteDiz(c, PACIENTE_1, "WAENSAIO-VP-2", "Pode ser as 15h?", "Maria");
		vencer();
		assertThat(rodarAgendador()).isZero();
		assertThat(PonteDasFalsas.nuvemPedidos()).hasSize(1);
		assertThat(enviosDe(c.instancia, PACIENTE_1)).hasSize(1);
	}

	@Test
	void passo6_transferir_sem_texto_da_ia_envia_a_mensagem_de_passagem_do_modelo_aplicado() {
		var c = ate4();
		String passagem = escalar(c.clienteId, String.class, "SELECT mensagem_transferencia FROM atendimento_config WHERE numero_id = ?", c.numeroId);
		assertThat(passagem).isNotBlank();
		assertThat(
				pacienteEResposta(c, PACIENTE_2, "WAENSAIO-TR-1", "Quero falar com uma pessoa, por favor", "Joana", Nuvem.transferir("pediu atendente", null)))
				.isEqualTo(1);
		long conversa = conversaDaClinica(c, PACIENTE_2);
		assertThat(escalar(c.clienteId, String.class, "SELECT estado FROM atendimento_conversa WHERE conversa_id = ?", conversa)).isEqualTo("humano");
		assertThat(enviosDe(c.instancia, PACIENTE_2)).containsExactly(passagem);
		assertThat(enviosDe(c.instancia, GRUPO_DA_CLINICA)).hasSize(1);
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM proximo_passo")).as("sem resumo, sem linha").isZero();
	}

	@Test
	void passo6_o_resumo_fora_do_contrato_nao_grava_nem_envia_nada_ao_paciente() {
		var c = ate4();
		var resumo = new LinkedHashMap<String, Object>();
		resumo.put("nome", "Maria");
		resumo.put("procedimento", "x".repeat(121));
		resumo.put("preferencia_horario", "manha");
		var decisao = decisaoDePreAgendamento();
		decisao.put("proximo_passo", resumo);
		assertThat(pacienteEResposta(c, PACIENTE_1, "WAENSAIO-VP-9", "Quero marcar", "Maria", Nuvem.decidir(decisao))).isEqualTo(1);
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM proximo_passo")).isZero();
		assertThat(enviosDe(c.instancia, PACIENTE_1)).isEmpty();
		assertThat(enviosDe(c.instancia, GRUPO_DA_CLINICA)).isEmpty();
	}
}
