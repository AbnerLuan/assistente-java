package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * Spec H: o leitor do {@code novidades.md} (CAH.1, CAH.3) e o teste do arquivo que vai na imagem (CAH.4: formato, ordem e a entrada do topo com data, título e ao menos uma linha).
 */
class NovidadesDoSistemaTest {

	private static final String BOA = """
			## 2026-11-29 — Configuração por conversa
			- Para: clientes
			- Agora dá para desligar a IA numa conversa específica.
			- Fica na tela de Conversas.
			- O que fazer: avisar as clínicas que usam o WhatsApp para coisas pessoais.
			<!-- pr: 93 -->
			""";

	@Test
	void cah1_separa_data_titulo_para_linhas_o_que_fazer_e_pr() {
		var leitura = NovidadesDoSistema.ler(BOA);
		assertThat(leitura.erros()).isEmpty();
		assertThat(leitura.entradas()).hasSize(1);
		var e = leitura.entradas().get(0);
		assertThat(e.data()).isEqualTo(LocalDate.of(2026, 11, 29));
		assertThat(e.titulo()).isEqualTo("Configuração por conversa");
		assertThat(e.para()).containsExactly("clientes");
		assertThat(e.linhas()).containsExactly("Agora dá para desligar a IA numa conversa específica.", "Fica na tela de Conversas.");
		assertThat(e.oQueFazer()).isEqualTo("avisar as clínicas que usam o WhatsApp para coisas pessoais.");
		assertThat(e.pr()).isEqualTo(93);
	}

	@Test
	void cah1_o_que_fazer_e_o_pr_sao_opcionais_e_para_aceita_os_dois() {
		var leitura = NovidadesDoSistema.ler("## 2026-11-28 — Só isto\n- Para: clientes e equipe\n- Uma linha.\n");
		assertThat(leitura.entradas()).hasSize(1);
		var e = leitura.entradas().get(0);
		assertThat(e.oQueFazer()).isNull();
		assertThat(e.pr()).isNull();
		assertThat(e.para()).containsExactly("clientes", "equipe");
	}

	@Test
	void cah3_entrada_quebrada_sai_e_as_outras_ficam() {
		var texto = BOA + "\n## 29/11 — data fora do formato\n- Para: equipe\n- x\n" + "\n## 2026-02-30 — data que não existe\n- Para: equipe\n- x\n"
				+ "\n## 2026-11-27 — Sem para\n- Uma linha.\n" + "\n## 2026-11-26 — Para errado\n- Para: gente\n- Uma linha.\n"
				+ "\n## 2026-11-25 — Sem linha\n- Para: equipe\n" + "\n## 2026-11-24 — Boa de novo\n- Para: equipe\n- Ok.\n";
		var leitura = NovidadesDoSistema.ler(texto);
		assertThat(leitura.entradas()).extracting(NovidadesDoSistema.Entrada::titulo).containsExactly("Configuração por conversa", "Boa de novo");
		assertThat(leitura.erros()).hasSize(5);
	}

	@Test
	void cah6_numero_conta_da_mais_antiga_e_a_descartada_nao_ocupa_numero() {
		var texto = """
				## 2026-11-29 — C
				- Para: equipe
				- x

				## 2026-11-28 — quebrada
				- Para: gente
				- x

				## 2026-11-27 — B
				- Para: equipe
				- x

				## 2026-11-26 — A
				- Para: equipe
				- x

				""";
		var leitura = NovidadesDoSistema.ler(texto);
		assertThat(leitura.entradas()).extracting(NovidadesDoSistema.Entrada::titulo).containsExactly("C", "B", "A");
		assertThat(leitura.entradas()).extracting(NovidadesDoSistema.Entrada::numero).containsExactly(3, 2, 1);
	}

	@Test
	void cah3_texto_vazio_ou_nulo_nao_lanca() {
		assertThat(NovidadesDoSistema.ler("").entradas()).isEmpty();
		assertThat(NovidadesDoSistema.ler(null).entradas()).isEmpty();
		assertThat(NovidadesDoSistema.ler("só um comentário\n- solto\n").erros()).isEmpty();
	}

	@Test
	void cah4_o_arquivo_da_imagem_esta_no_formato_em_ordem_e_com_a_entrada_do_topo_completa() throws Exception {
		String texto;
		try (var in = new ClassPathResource(NovidadesDoSistema.ARQUIVO).getInputStream()) {
			texto = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		assertThat(texto).as("sem CRLF").doesNotContain("\r");
		var leitura = NovidadesDoSistema.ler(texto);
		assertThat(leitura.erros()).as("nenhuma entrada quebrada").isEmpty();
		assertThat(leitura.entradas()).isNotEmpty();
		assertThat(texto.lines().filter(l -> l.startsWith("## ")).count()).isEqualTo(leitura.entradas().size());
		var topo = leitura.entradas().get(0);
		assertThat(topo.data()).isNotNull();
		assertThat(topo.titulo()).isNotBlank();
		assertThat(topo.linhas()).isNotEmpty();
		for (var e : leitura.entradas()) {
			assertThat(e.linhas()).as(e.titulo()).hasSizeBetween(1, NovidadesDoSistema.MAXIMO_DE_LINHAS);
		}
		for (int i = 1; i < leitura.entradas().size(); i++) {
			assertThat(leitura.entradas().get(i).data()).as("mais recente em cima").isBeforeOrEqualTo(leitura.entradas().get(i - 1).data());
		}
	}

	/** Termos de bastidor que o cliente não conhece: o que aparece em "Para: clientes" é dito do jeito de quem usa (spec X lote 4, CAX16.8). */
	private static final java.util.regex.Pattern TERMOS_INTERNOS = java.util.regex.Pattern.compile(
			"ver como|ficha do cliente|sombra|servidor|fotografia|token|endpoint|backend|deploy|webhook|\\bAPI\\b|migra[çc]|flyway|painel da equipe|inst[âa]ncia|\\bjid\\b|\\bRLS\\b|banco de dados|Evolution|atend-",
			java.util.regex.Pattern.CASE_INSENSITIVE);

	@Test
	void cax16_8_as_entradas_para_clientes_nao_falam_em_termo_de_bastidor() throws Exception {
		String texto;
		try (var in = new ClassPathResource(NovidadesDoSistema.ARQUIVO).getInputStream()) {
			texto = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		for (var e : NovidadesDoSistema.ler(texto).entradas()) {
			if (!e.para().contains("clientes")) {
				continue;
			}
			for (var linha : e.linhas()) {
				// "Para a equipe: ..." é a parte da entrada dirigida à equipe
				if (linha.startsWith("Para a equipe")) {
					continue;
				}
				assertThat(TERMOS_INTERNOS.matcher(linha).find()).as(e.titulo() + ": " + linha).isFalse();
			}
			if (e.oQueFazer() != null) {
				assertThat(TERMOS_INTERNOS.matcher(e.oQueFazer()).find()).as(e.titulo() + ": o que fazer").isFalse();
			}
		}
	}

	@Test
	void cax16_8_o_leitor_pega_um_termo_de_bastidor_numa_entrada_para_clientes() {
		var ruim = NovidadesDoSistema.ler("## 2026-12-12 — Teste\n- Para: clientes\n- A equipe abre o Ver como do cliente.\n").entradas().get(0);
		assertThat(TERMOS_INTERNOS.matcher(ruim.linhas().get(0)).find()).isTrue();
	}
}
