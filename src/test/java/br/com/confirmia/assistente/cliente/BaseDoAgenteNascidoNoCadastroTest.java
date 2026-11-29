package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.texto.SecoesDaBase;

/**
 * Lote C, I3 x I4: o agente do número nasce com a base do modelo do segmento (texto com {@code [A JU ESCREVE]} e os títulos do modelo, que a I4 lê como apelidos). Essa base
 * ainda não é "escrita de verdade": as respostas do cadastro continuam sendo sugeridas nas seções, e a IA só responde depois que a seção "Serviços e preços" é preenchida (D7).
 * Dados sintéticos.
 */
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.atendimento.provedor=nuvem",
		"assistente.anthropic-api-key=chave-falsa-curta"})
class BaseDoAgenteNascidoNoCadastroTest extends BaseDoPainelDoCliente {

	private static final long NUMERO = 202;
	private static final String ROTA = "/api/cliente/atendimento/" + NUMERO;

	private String token;
	private String baseDoModelo;

	@BeforeEach
	void semear() throws IOException {
		token = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", Map.of("cliente_config", "editar", "numeros", "editar", "atendimento_indicadores", "ver"));
		numeroDoCliente(2, NUMERO, "atend-c2-2", "conectado");
		baseDoModelo = new String(new ClassPathResource("nichos/estetica/base.md").getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO formulario_de_ativacao (respostas, versao_do_formulario, criado_em, atualizado_em) VALUES "
						+ "('{\"servicos_e_precos\":\"Limpeza de pele: R$ 150\",\"perguntas_frequentes\":\"A avaliação é gratuita? Sim.\"}'::jsonb, 1, now(), now())");
		// o que o nascimento do agente grava: a base do modelo, como está
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"UPDATE atendimento_config SET ia_base = E'" + baseDoModelo.replace("'", "''").replace("\n", "\n") + "' WHERE numero_id = " + NUMERO);
	}

	@Test
	void a_base_do_modelo_ainda_tem_marcador_e_sem_servicos_escritos_a_ia_nao_responde() {
		assertThat(SecoesDaBase.comMarcador(baseDoModelo)).isTrue();
		assertThat(SecoesDaBase.temServicos(baseDoModelo)).as("D7: serviços com marcador não valem").isFalse();
	}

	@Test
	void as_respostas_do_cadastro_ainda_sao_sugeridas_sobre_a_base_do_agente_e_nada_e_gravado() {
		var r = corpo(pedirFora("GET", ROTA, token, null));
		assertThat(r.get("base_sugerida").asBoolean()).isTrue();
		String informacoes = r.get("informacoes").asString();
		assertThat(informacoes).contains("## Serviços e preços\nLimpeza de pele: R$ 150").contains("## Perguntas frequentes\nA avaliação é gratuita? Sim.");
		assertThat(SecoesDaBase.temServicos(informacoes)).as("depois de salvar, a IA passa a ter serviços").isTrue();
		assertThat(comoSuperusuario("SELECT ia_base FROM atendimento_config WHERE numero_id = " + NUMERO)).isEqualTo(baseDoModelo);
	}
}
