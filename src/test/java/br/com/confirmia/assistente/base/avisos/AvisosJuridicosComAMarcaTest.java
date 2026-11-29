package br.com.confirmia.assistente.base.avisos;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.avisos.ModelosDeAvisoJuridico.DocumentoAceito;
import br.com.confirmia.assistente.base.email.RegrasDaMarcaNoEmail;

/** Spec L (CAL.9): os dois e-mails jurídicos usam o modelo único e seguem as regras da marca (CAL.1 a CAL.4), sem mudar o conteúdo do texto puro. */
class AvisosJuridicosComAMarcaTest {

	@Test
	void cal9_fim_do_teste_segue_a_marca() {
		var e = ModelosDeAvisoJuridico.fimDoTeste("ana@exemplo.test", LocalDate.of(2026, 10, 30), "https://app.exemplo/admin/",
				"https://app.exemplo/api/conta/termos/teste/1",
				"fim-teste:1");
		RegrasDaMarcaNoEmail.conferir("fimDoTeste", e);
		RegrasDaMarcaNoEmail.conferirLinkEmTexto("fimDoTeste", e, "https://app.exemplo/admin/");
		assertThat(e.html()).contains("Faltam 3 dias para o fim do seu teste").contains("Abrir o painel").contains("termina em 30/10/2026");
		assertThat(e.texto()).startsWith("Faltam 3 dias para o fim do seu teste\n\n").contains("Acompanhe o seu teste no painel: https://app.exemplo/admin/")
				.endsWith("Aviso automático. Este e-mail só é enviado uma vez.\n");
	}

	@Test
	void cal9_aceite_segue_a_marca_e_lista_os_documentos() {
		var e = ModelosDeAvisoJuridico.confirmacaoDoAceite("ana@exemplo.test",
				List.of(new DocumentoAceito("Termos de Uso", "3", "https://app.exemplo/api/conta/termos/termos/3"),
						new DocumentoAceito("Política <de> Privacidade", "2", "https://app.exemplo/api/conta/termos/privacidade/2")),
				"aceite:1");
		RegrasDaMarcaNoEmail.conferir("aceite", e);
		assertThat(e.html()).contains("Aceite registrado").contains("Termos de Uso, versão 3").contains("Política &lt;de&gt; Privacidade")
				.contains("href=\"https://app.exemplo/api/conta/termos/termos/3\"");
		assertThat(e.texto()).contains("- Termos de Uso, versão 3: https://app.exemplo/api/conta/termos/termos/3\n")
				.endsWith("O aceite fica registrado com a data, o IP e a versão. Se não foi você, avise o suporte.\n");
	}
}
