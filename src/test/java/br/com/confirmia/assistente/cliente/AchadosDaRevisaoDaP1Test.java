package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Os achados do /code-review da P1 (spec P): o CSV por tipo de sessão (D7), o destaque só com os números com horário (D7), o "responsável" fora do "ver como" (D18), a conversa de
 * teste só com envio da IA (D14) e o padrão vazio do WhatsApp do suporte (D3). Tudo sintético, sem rede.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class AchadosDaRevisaoDaP1Test extends BaseDoPainelDoCliente {

	private static final String CSV = "/api/atendimento/indicadores.csv";
	private String tokenDeB;

	@BeforeEach
	void cenario() {
		tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		conversaComResposta(2, 211, 201, "5542999990011@s.whatsapp.net", "2026-10-14T20:00:00", 1);
	}

	private static void semear(String... comandos) {
		PostgresDeTeste.compartilhado().semearComoDono(2, comandos);
	}

	@Test
	void d7_csv_o_usuario_do_cliente_da_403_com_a_chave_ligada() {
		assertThat(status(obterFora(CSV, tokenDeB))).isEqualTo(403);
	}

	@Test
	void d7_csv_a_equipe_no_ver_como_baixa_o_csv() {
		for (String modo : new String[]{"ver", "editar"}) {
			String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, modo, "editar".equals(modo) ? "conferir a pedido" : null));
			assertThat(status(obterFora(CSV, acesso))).as(modo).isEqualTo(200);
		}
	}

	@Test
	void d7_csv_o_usuario_da_instalacao_baixa_o_csv() {
		assertThat(status(obterFora(CSV, usuarioDoCliente(1, USUARIO_DE_A, "ana.a", funcoesDoCliente())))).isEqualTo(200);
	}

	@Test
	void d7_o_destaque_nao_conta_as_conversas_de_um_numero_sem_horario() {
		numeroDoCliente(2, 202, "atend-b2", "conectado");
		semear("UPDATE atendimento_config SET horario_json = '{}' WHERE numero_id = 202");
		for (int i = 0; i < 6; i++) {
			conversaComResposta(2, 230 + i, 202, "55429999901" + (20 + i) + "@s.whatsapp.net", "2026-10-14T20:0" + i + ":00", 1);
		}
		var inicio = corpo(obterFora("/api/cliente/inicio", tokenDeB));
		assertThat(inicio.get("atendidas").asLong()).as("o total conta os dois números").isEqualTo(7);
		assertThat(inicio.get("fora_do_horario").asLong()).as("só a conversa do 201, que tem horário").isEqualTo(1);
	}

	@Test
	void d18_na_sessao_de_acesso_ver_o_responsavel_e_false_e_no_editar_continua_true() {
		String ver = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		assertThat(corpo(painelComo(ver)).get("responsavel").asBoolean()).isFalse();
		String editar = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "conferir a pedido"));
		assertThat(corpo(painelComo(editar)).get("responsavel").asBoolean()).isTrue();
		assertThat(corpo(painelComo(tokenDeB)).get("responsavel").asBoolean()).isTrue();
	}

	@Test
	void d14_a_conversa_de_teste_exige_um_envio_da_ia() {
		// um envio gravado cuja mensagem é do contato (ou sem mensagem) não é a conversa de teste
		semear("UPDATE mensagem SET wa_msg_id = 'U1' WHERE conversa_id = 211 AND papel = 'user'",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (201, 'U1', 211, now())",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (201, 'SEM-MENSAGEM', 211, now())");
		assertThat(texto(painelComo(tokenDeB))).contains("\"passo\":\"teste\",\"feito\":false");
		semear("UPDATE mensagem SET wa_msg_id = 'A1' WHERE conversa_id = 211 AND papel = 'assistant'",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (201, 'A1', 211, now())");
		assertThat(texto(painelComo(tokenDeB))).contains("\"passo\":\"teste\",\"feito\":true");
	}

	@Test
	void d3_o_padrao_do_whatsapp_do_suporte_no_application_properties_e_vazio() throws Exception {
		String linha = Files.readAllLines(Path.of("src/main/resources/application.properties")).stream()
				.filter(l -> l.startsWith("assistente.painel-cliente.suporte-whatsapp=")).findFirst().orElseThrow();
		assertThat(linha).isEqualTo("assistente.painel-cliente.suporte-whatsapp=${SUPORTE_WHATSAPP:}");
		assertThat(new PainelDoClienteProperties(true, "").suporteWhatsapp()).isEmpty();
	}
}
