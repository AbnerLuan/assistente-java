package br.com.confirmia.assistente.atendimento.relatorios;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAR.5 e CAR.22 (spec R, D12): com sentinelas semeadas (nome de contato, telefone, texto de mensagem sobre procedimento, procedimento e nome do próximo passo), nenhuma
 * aparece no conteúdo guardado, na resposta, no log nem no {@code log_servidor}; o conteúdo só tem as chaves do {@code ConteudoDoRelatorio}.
 */
@ExtendWith(OutputCaptureExtension.class)
class RelatorioSemDadoPessoalTest extends BaseDosRelatorios {

	private static final List<String> SENTINELAS = List.of("Sentinela", "botox", "5542999", "procedimento-sentinela", "nome-sentinela", "Contato Sintetico");
	@org.springframework.beans.factory.annotation.Autowired
	private MarcosDoRelatorio marcos;
	private String token;

	@BeforeEach
	void cenario() {
		token = usuarioDoCliente(2, USUARIO_GESTAO_B, "gestao.b", gestao());
		numeroDoCliente(2, 201, "atend-b1");
		conversaComResposta(2, 211, 201, "2026-10-13T20:00:00", 1, "quero botox Sentinela");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, criado_em, atualizado_em) "
						+ "VALUES (211, 201, 'w-1', 'nome-sentinela', 'procedimento-sentinela', 'tarde', 'marcado', now(), now())");
	}

	@Test
	void car5_nenhuma_sentinela_no_conteudo_na_resposta_no_log_nem_no_log_do_servidor(CapturedOutput saida) {
		var emitida = pedirFora("POST", "/api/cliente/relatorios", token, "{\"desde\":\"2026-10-12\",\"ate\":\"2026-10-14\"}");
		assertThat(status(emitida)).isEqualTo(201);
		long id = corpo(emitida).get("id").asLong();
		String lido = texto(obterFora("/api/cliente/relatorios/" + id, token));
		String previa = texto(obterFora("/api/cliente/relatorios/previa?desde=2026-10-12&ate=2026-10-14", token));
		String guardado = comoSuperusuario("SELECT conteudo::text FROM relatorio_emitido WHERE id = " + id);

		for (String sentinela : SENTINELAS) {
			assertThat(texto(emitida)).as("resposta do POST: " + sentinela).doesNotContainIgnoringCase(sentinela);
			assertThat(lido).as("resposta do GET: " + sentinela).doesNotContainIgnoringCase(sentinela);
			assertThat(previa).as("prévia: " + sentinela).doesNotContainIgnoringCase(sentinela);
			assertThat(guardado).as("conteúdo guardado: " + sentinela).doesNotContainIgnoringCase(sentinela);
			assertThat(saida.getAll()).as("log: " + sentinela).doesNotContainIgnoringCase(sentinela);
			assertThat(comoSuperusuario("SELECT count(*) FROM log_servidor WHERE mensagem ILIKE '%" + sentinela + "%'")).as("log_servidor: " + sentinela)
					.isEqualTo("0");
		}
		assertThat(saida.getAll()).as("o log leva tipo e id").contains("Relatório periodo emitido (id " + id + ")");
	}

	@Test
	void car22_nenhuma_sentinela_no_mensal_nem_no_log(CapturedOutput saida) {
		aprovadoEm(2, "2026-10-15 10:00:00-03");
		conversaComResposta(2, 212, 201, "2026-12-10T20:00:00", 1, "quero botox Sentinela");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, criado_em, atualizado_em) "
						+ "VALUES (212, 201, 'w-2', 'nome-sentinela', 'procedimento-sentinela', 'tarde', 'marcado', now(), now())");
		relogio.definir(java.time.LocalDateTime.of(2027, 1, 1, 7, 0, 0));
		br.com.confirmia.assistente.base.teste.ForaDoContexto.chamar(marcos::volta);
		String guardado = comoSuperusuario("SELECT conteudo::text FROM relatorio_emitido WHERE tenant_id = 2 AND tipo = 'mensal'");
		assertThat(guardado).isNotNull();
		token = tokenDoUsuario(USUARIO_GESTAO_B);
		long id = Long.parseLong(comoSuperusuario("SELECT id FROM relatorio_emitido WHERE tenant_id = 2 AND tipo = 'mensal'"));
		String lido = texto(obterFora("/api/cliente/relatorios/" + id, token));
		for (String sentinela : SENTINELAS) {
			assertThat(guardado).as("mensal guardado: " + sentinela).doesNotContainIgnoringCase(sentinela);
			assertThat(lido).as("mensal lido: " + sentinela).doesNotContainIgnoringCase(sentinela);
			assertThat(saida.getAll()).as("log: " + sentinela).doesNotContainIgnoringCase(sentinela);
		}
		assertThat(saida.getAll()).contains("Relatório mensal emitido (id " + id + ")");
	}

	@Test
	void car5_o_conteudo_guardado_so_tem_as_chaves_do_conteudo_do_relatorio() {
		long id = corpo(pedirFora("POST", "/api/cliente/relatorios", token, "{\"desde\":\"2026-10-12\",\"ate\":\"2026-10-14\"}")).get("id").asLong();
		var conteudo = JSON.readTree(comoSuperusuario("SELECT conteudo::text FROM relatorio_emitido WHERE id = " + id));
		assertThat(conteudo.propertyNames()).containsExactlyInAnyOrder("desde", "ate", "dias", "abertura", "numeros", "retomadas", "proximos_passos",
				"mapa_hora");
		assertThat(conteudo.get("numeros").propertyNames()).containsExactlyInAnyOrder("atendidas", "fora_do_horario", "fora_do_horario_respondidas",
				"primeira_resposta_mediana_s", "passadas_para_a_equipe", "contatos_novos");
	}
}
