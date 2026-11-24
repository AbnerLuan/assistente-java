package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.atendimento.Retencao;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CA17.27: a regressão da exclusão por titular (retencao.py:118-158, CA42.17 do Python), sem código novo. A 12a já portou parte de
 * test_spec42_retencao_fios.py no RetencaoTest e no RetencaoUnidadeTest; aqui ficam os casos que nenhuma das duas contou
 * (telefone na resposta do assistente, número maior que contém o telefone, vizinhos por pontuação, texto com NUL/emoji, garantia 1,
 * rota sem autenticação). Dos 21 de 22 testes, o do ruff (test_ca42_17_headers_admin_importado_para_o_ruff) não se porta. Dos 48
 * de test_spec08_retencao_titular.py nenhum é da assistente: os que contam assistente_fios já estão na 12a e na 14.
 */
class RetencaoDosFiosTest extends BaseDaAssistente {

	@Autowired
	private Retencao retencao;

	private void fio(String fioId, String texto, String fontes) {
		jdbc.sql("INSERT INTO assistente_tecnica_mensagem (fio_id, usuario_id, login, papel, texto, fontes_json, criado_em) VALUES (?, NULL, 'tec', "
				+ "'user', ?, NULL, ?)").params(fioId, texto, agoraMenos(1, false)).update();
		jdbc.sql("INSERT INTO assistente_tecnica_mensagem (fio_id, usuario_id, login, papel, texto, fontes_json, criado_em) VALUES (?, NULL, 'tec', "
				+ "'assistant', 'resposta', ?, ?)").params(fioId, fontes, agoraMenos(1, false)).update();
	}

	private static String fonte(long conversaId) {
		return "[{\"ferramenta\":\"mensagens_conversa\",\"argumentos\":{\"conversa_id\":" + conversaId + "}}]";
	}

	private Set<String> fiosQueRestam() {
		return new TreeSet<>(jdbc.sql("SELECT DISTINCT fio_id FROM assistente_tecnica_mensagem").query(String.class).list());
	}

	private int apaga(String jid) {
		Map<String, ?> r = retencao.apagarTitular(numA, jid);
		return ((Number) r.get("assistente_fios")).intValue();
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_telefone_na_resposta_do_assistente_tambem_conta
	@Test
	void ca17_27_telefone_na_resposta_do_assistente_tambem_conta() {
		semearConversa(numA, CLI, "Cliente", "ia");
		fio("na_resposta", "pergunta qualquer", null);
		jdbc.sql("UPDATE assistente_tecnica_mensagem SET texto = 'o cliente 5542999990001 está sem sinal' WHERE papel = 'assistant'").update();
		assertThat(apaga(CLI)).isEqualTo(1);
		assertThat(fiosQueRestam()).isEmpty();
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_telefone_contido_num_numero_maior_fica
	@Test
	void ca17_27_telefone_contido_num_numero_maior_fica() {
		semearConversa(numA, CLI, "Cliente", "ia");
		fio("maior", "protocolo 15542999990001 e 55429999900019", null);
		assertThat(apaga(CLI)).isZero();
		assertThat(fiosQueRestam()).containsExactly("maior");
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_numero_vizinho_separado_por_pontuacao_nao_impede_a_exclusao
	@Test
	void ca17_27_numero_vizinho_separado_por_pontuacao_nao_impede_a_exclusao() {
		for (String texto : List.of("pedido 12 +55 (42) 99999-0001", "protocolo 7 +55 42 99999-0001", "+55 (42) 99999-0001 2", "ref 3, +55 42 99999-0001, 4",
				"pedido 12 - 554299990001")) {
			jdbc.sql("DELETE FROM assistente_tecnica_mensagem").update();
			semearConversa(numA, CLI, "Cliente", "ia");
			fio("vizinho", texto, null);
			assertThat(apaga(CLI)).as(texto).isEqualTo(1);
			assertThat(fiosQueRestam()).as(texto).isEmpty();
			jdbc.sql("DELETE FROM atendimento_conversa").update();
			jdbc.sql("DELETE FROM conversa").update();
		}
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_telefone_parecido_fica
	@Test
	void ca17_27_telefone_parecido_fica() {
		semearConversa(numA, CLI, "Cliente", "ia");
		Map<String, String> parecidos = Map.of("troca_ultimo", "cliente 5542999990011", "troca_ddd", "cliente 5543999990001", "um_digito_a_menos",
				"cliente 554299999000", "texto_sem_numero", "falha 502 no gateway as 12:30", "id_de_pedido", "ped-0001 ped-5542");
		parecidos.forEach((k, v) -> fio(k, v, null));
		assertThat(apaga(CLI)).isZero();
		assertThat(fiosQueRestam()).containsExactlyInAnyOrderElementsOf(parecidos.keySet());
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_fontes_json_nulo_e_texto_com_caracteres_estranhos
	@Test
	void ca17_27_fontes_json_nulo_e_texto_com_nul_e_emoji() {
		semearConversa(numA, CLI, "Cliente", "ia");
		fio("nulo", "sem telefone " + pontoDeCodigo(0x1F600) + " ação", null);
		fio("com_nul", "\u0001 5542999990001 \u0001", null);
		assertThat(apaga(CLI)).isEqualTo(1);
		assertThat(fiosQueRestam()).containsExactly("nulo");
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_nada_na_tabela_nao_quebra
	@Test
	void ca17_27_nada_na_tabela_nao_quebra() {
		semearConversa(numA, CLI, "Cliente", "ia");
		assertThat(apaga(CLI)).isZero();
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_garantia_1_nada_de_outra_conversa_e_apagado
	@Test
	void ca17_27_garantia_1_nada_de_outra_conversa_e_apagado() {
		long alvo = semearConversa(numA, CLI, "Cliente", "ia");
		long outroNumero = semearConversa(numB, CLI, "Cliente", "ia");
		long vizinho = semearConversa(numA, CLI2, "Vizinho", "ia");
		for (long c : new long[]{alvo, outroNumero, vizinho}) {
			mensagem(c, "user", "dado " + c, agoraMenos(5, false), null);
		}
		fio("meu", "x", fonte(alvo));
		fio("do_vizinho", "cliente 5542999990002", fonte(vizinho));
		fio("do_outro_numero", "x", fonte(outroNumero));
		apaga(CLI);
		assertThat(fiosQueRestam()).containsExactlyInAnyOrder("do_outro_numero", "do_vizinho");
		assertThat(jdbc.sql("SELECT count(*) FROM mensagem WHERE conversa_id = ?").param(vizinho).query(Long.class).single()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM mensagem WHERE conversa_id = ?").param(outroNumero).query(Long.class).single()).isEqualTo(1);
		assertThat(PostgresDeTeste.chavesEstrangeirasSemValidar()).isEmpty();
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_sem_autenticacao_a_rota_nao_apaga_nada
	@Test
	void ca17_27_sem_autenticacao_a_rota_nao_apaga_nada() {
		long alvo = semearConversa(numA, CLI, "Cliente", "ia");
		fio("x", "x", fonte(alvo));
		var r = http("DELETE", API + "/contatos/" + numA + "/" + CLI, null, (String) null);
		assertThat(r.status()).isIn(401, 403);
		assertThat(fiosQueRestam()).containsExactly("x");
		assertThat(jdbc.sql("SELECT count(*) FROM conversa WHERE id = ?").param(alvo).query(Long.class).single()).isEqualTo(1);
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_exclusao_repetida_devolve_zero_na_segunda (pela rota DELETE da 14)
	@Test
	void ca17_27_pela_rota_a_exclusao_conta_fios_e_a_segunda_devolve_zero() {
		long alvo = semearConversa(numA, CLI, "Cliente", "ia");
		fio("f1", "x", fonte(alvo));
		fio("f2", "tel 5542999990001", null);
		var r = delete("/contatos/" + numA + "/" + CLI);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.json().path("assistente_fios").asInt()).isEqualTo(2);
		assertThat(delete("/contatos/" + numA + "/" + CLI).json().path("assistente_fios").asInt()).isZero();
	}
}
