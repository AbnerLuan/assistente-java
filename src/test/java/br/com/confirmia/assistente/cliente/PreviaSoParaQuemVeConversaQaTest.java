package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA adversarial da D17.1 (spec P): quem não tem {@code atendimento_conversas} não vê o texto de nenhuma mensagem (nem a prévia da última) na fila "Esperando você", na lista de sem
 * resposta nem no Início. Mensagem sintética com marca única para a varredura do corpo.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class PreviaSoParaQuemVeConversaQaTest extends BaseDoPainelDoCliente {

	private static final String MARCA = "SEGREDO-DE-SAUDE-PROCEDIMENTO-XYZ";

	@BeforeEach
	void cenario() {
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (211, 201, '5542999990011@s.whatsapp.net', 'Contato Sintetico', 'individual', '2026-10-15T13:00:00')",
				"INSERT INTO atendimento_conversa (conversa_id, estado, aguardando_humano_desde, atualizado_em) VALUES (211, 'humano', '2026-10-15T13:02:00', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (211, '5542999990011@s.whatsapp.net', 'user', '" + MARCA
						+ "', '2026-10-15T13:00:00')");
	}

	private String semConversas() {
		return usuarioDoCliente(2, 291, "fila.b", Map.of("atendimento_fila", "ver", "atendimento_indicadores", "ver"));
	}

	@Test
	void d17_1_a_fila_esperando_voce_nao_mostra_a_ultima_mensagem_para_quem_nao_tem_atendimento_conversas() {
		var fila = obterFora("/api/atendimento/aguardando", semConversas());
		assertThat(status(fila)).isEqualTo(200);
		assertThat(texto(fila)).doesNotContain(MARCA);
	}

	@Test
	void d17_1_a_lista_de_sem_resposta_nao_mostra_texto_para_quem_so_tem_indicadores() {
		var semResposta = obterFora("/api/atendimento/indicadores/sem-resposta", semConversas());
		assertThat(status(semResposta)).isEqualTo(200);
		assertThat(texto(semResposta)).doesNotContain(MARCA);
	}

	@Test
	void d17_1_o_inicio_nao_tem_texto_de_mensagem_e_a_conversa_e_as_mensagens_dao_403() {
		String token = semConversas();
		assertThat(texto(obterFora("/api/cliente/inicio", token))).doesNotContain(MARCA);
		assertThat(status(obterFora("/api/atendimento/conversas/211", token))).isEqualTo(403);
		assertThat(status(obterFora("/api/atendimento/conversas/211/mensagens", token))).isEqualTo(403);
	}

	@Test
	void d17_1_quem_tem_as_conversas_ve_a_previa_na_fila_como_hoje() {
		String comConversas = usuarioDoCliente(2, 292, "conv.b", Map.of("atendimento_fila", "ver", "atendimento_conversas", "ver"));
		assertThat(status(obterFora("/api/atendimento/conversas/211/mensagens", comConversas))).isEqualTo(200);
		assertThat(texto(obterFora("/api/atendimento/conversas/211/mensagens", comConversas))).contains(MARCA);
	}
}
