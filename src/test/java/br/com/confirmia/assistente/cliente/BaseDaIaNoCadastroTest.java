package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec I, I4, CAI4.2 e CAI4.4: as respostas antigas do cadastro (serviços, perguntas e o horário em texto) aparecem nas seções vazias da base do cliente em {@code GET
 * /api/cliente/atendimento/{id}} sem gravar nada e sem trocar o que foi escrito; o que o cliente salva volta como está, na ordem das seções. Provedor "nuvem" com chave sintética
 * (nenhuma chamada sai). Dados sintéticos.
 */
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.atendimento.provedor=nuvem",
		"assistente.anthropic-api-key=chave-falsa-curta"})
class BaseDaIaNoCadastroTest extends BaseDoPainelDoCliente {

	private static final long NUMERO = 201;
	private static final String ROTA = "/api/cliente/atendimento/" + NUMERO;

	private String token;

	@BeforeEach
	void semear() {
		token = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", Map.of("cliente_config", "editar", "numeros", "editar", "atendimento_indicadores", "ver"));
		numeroDoCliente(2, NUMERO, "atend-c2-1", "conectado");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO formulario_de_ativacao (respostas, versao_do_formulario, criado_em, atualizado_em) VALUES "
						+ "('{\"servicos_e_precos\":\"Limpeza de pele: R$ 150\",\"perguntas_frequentes\":\"A avaliação é gratuita? Sim.\","
						+ "\"horario_de_atendimento\":\"Segunda a sexta, das 9h às 18h\"}'::jsonb, 1, now(), now())");
	}

	private String informacoes() {
		return corpo(pedirFora("GET", ROTA, token, null)).get("informacoes").asString();
	}

	private void base(String texto) {
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"UPDATE atendimento_config SET ia_base = " + (texto == null ? "NULL" : "E'" + texto + "'") + " WHERE numero_id = " + NUMERO);
	}

	@Test
	void cai42_as_respostas_antigas_aparecem_nas_secoes_vazias_sem_gravar_nada() {
		base(null);
		assertThat(corpo(pedirFora("GET", ROTA, token, null)).get("base_sugerida").asBoolean()).isTrue();
		// sem grade de horários (o número do teste nasce com uma): o horário em texto do cadastro entra em "Outras informações"
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE atendimento_config SET horario_json = '{}'::jsonb WHERE numero_id = " + NUMERO);
		assertThat(informacoes()).isEqualTo("## Serviços e preços\nLimpeza de pele: R$ 150\n\n## Perguntas frequentes\nA avaliação é gratuita? Sim.\n\n"
				+ "## Outras informações\nHorário de atendimento: Segunda a sexta, das 9h às 18h");
		assertThat(comoSuperusuario("SELECT coalesce(ia_base, 'nulo') FROM atendimento_config WHERE numero_id = " + NUMERO)).isEqualTo("nulo");
	}

	@Test
	void cai42_o_que_o_cliente_escreveu_nunca_e_trocado() {
		base("## Serviços e preços\nDepilação: R$ 90\n\n## Outras informações\nAbrimos aos sábados");
		// base já gravada pelo cliente (sem marcador): nada é sugerido, nem nas seções vazias
		assertThat(informacoes()).isEqualTo("## Serviços e preços\nDepilação: R$ 90\n\n## Outras informações\nAbrimos aos sábados");
	}

	@Test
	void cai42_o_marcador_do_modelo_conta_como_vazio_e_a_grade_de_horarios_segura_o_horario_em_texto() {
		base("## Serviços e preços (a partir de)\n- [A ESCREVER: procedimento 1]");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"UPDATE atendimento_config SET horario_json = '{\"seg\":[[\"08:00\",\"12:00\"]]}'::jsonb WHERE numero_id = " + NUMERO);
		assertThat(informacoes()).isEqualTo("## Serviços e preços\nLimpeza de pele: R$ 150\n\n## Perguntas frequentes\nA avaliação é gratuita? Sim.");
	}

	@Test
	void cai42_salvar_outra_etapa_antes_nao_some_com_a_sugestao_mas_salvar_a_base_mesmo_vazia_some() {
		var r = pedirFora("PUT", ROTA, token, "{\"instrucoes\":\"Fale com carinho\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(comoSuperusuario("SELECT ia_base IS NULL FROM atendimento_config WHERE numero_id = " + NUMERO)).as("o PUT das instruções não toca a base")
				.isEqualTo("t");
		assertThat(corpo(pedirFora("GET", ROTA, token, null)).get("base_sugerida").asBoolean()).isTrue();
		// salvar a etapa da base com tudo apagado grava um espaço (nunca NULL) e a sugestão não volta
		assertThat(status(pedirFora("PUT", ROTA, token, "{\"informacoes\":\"\"}"))).isEqualTo(200);
		assertThat(comoSuperusuario("SELECT ia_base IS NULL FROM atendimento_config WHERE numero_id = " + NUMERO)).isEqualTo("f");
		assertThat(corpo(pedirFora("GET", ROTA, token, null)).has("base_sugerida")).isFalse();
		assertThat(informacoes().strip()).isEmpty();
	}

	@Test
	void cai44_o_que_o_cliente_salva_volta_como_esta_e_a_ia_so_passa_a_ter_servicos_depois_de_salvar() {
		String texto = "## Serviços e preços\nLimpeza de pele: R$ 150\n\n## Formas de pagamento\nPix";
		var r = pedirFora("PUT", ROTA, token, "{\"informacoes\":\"" + texto.replace("\n", "\\n") + "\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(comoSuperusuario("SELECT ia_base FROM atendimento_config WHERE numero_id = " + NUMERO)).isEqualTo(texto);
		// depois da primeira gravação do cliente nada é sugerido de novo: a seção apagada e salva não volta
		assertThat(informacoes()).isEqualTo(texto);
		assertThat(corpo(pedirFora("GET", ROTA, token, null)).has("base_sugerida")).isFalse();
	}
}
