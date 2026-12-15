package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** QA do lote 4 (CAX16.8): as entradas "Para: clientes" também no título e com uma lista maior de termos de bastidor. */
class NovidadesParaClientesQaTest {

	private static final Pattern TERMOS = Pattern.compile(
			"ver como|ficha do cliente|sombra|servidor|token|endpoint|backend|deploy|webhook|\\bAPI\\b|migra[çc]|flyway|inst[âa]ncia|\\bjid\\b|\\bRLS\\b|banco de dados|Evolution|"
					+ "\\bJSON\\b|\\bSQL\\b|\\bcron\\b|\\.env|\\bspec\\b|atend-|stack ?trace|traceback|\\bUUID\\b",
			Pattern.CASE_INSENSITIVE);

	private static NovidadesDoSistema.Leitura ler() throws Exception {
		try (var in = new ClassPathResource(NovidadesDoSistema.ARQUIVO).getInputStream()) {
			return NovidadesDoSistema.ler(new String(in.readAllBytes(), StandardCharsets.UTF_8));
		}
	}

	@Test
	void cax16_8_qa_titulo_linhas_e_o_que_fazer_das_entradas_para_clientes_sem_termo_de_bastidor() throws Exception {
		var achados = new ArrayList<String>();
		for (var e : ler().entradas()) {
			if (!e.para().contains("clientes")) {
				continue;
			}
			var textos = new ArrayList<String>();
			textos.add(e.titulo());
			textos.addAll(e.linhas().stream().filter(l -> !l.startsWith("Para a equipe")).toList());
			if (e.oQueFazer() != null) {
				textos.add(e.oQueFazer());
			}
			for (var t : textos) {
				var m = TERMOS.matcher(t);
				if (m.find()) {
					achados.add(e.titulo() + " -> '" + m.group() + "' em: " + t);
				}
			}
		}
		assertThat(achados).as("termos de bastidor em entradas para clientes").isEmpty();
	}

	@Test
	void cax16_8_qa_a_entrada_do_lote_existe() throws Exception {
		// Não fixa a posição: cada PR seguinte põe a sua entrada em cima desta.
		var entrada = ler().entradas().stream().filter(e -> e.titulo().contains("Números e telas da equipe")).findFirst();
		assertThat(entrada).isPresent();
		assertThat(entrada.get().linhas()).isNotEmpty();
	}
}
