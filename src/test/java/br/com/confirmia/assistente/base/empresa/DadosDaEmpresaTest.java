package br.com.confirmia.assistente.base.empresa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import org.junit.jupiter.api.Test;

/** Spec CN, CN2: a fonte única dos dados da empresa. O padrão do código é o do {@code application.properties} de produção; campo vazio volta ao padrão; formato errado derruba a subida. */
class DadosDaEmpresaTest {

	@Test
	void cn2_o_padrao_e_o_do_cartao_do_cnpj_e_igual_ao_application_properties() throws Exception {
		assertThat(DadosDaEmpresa.PADRAO.razaoSocial()).isEqualTo("Deu Retorno Ltda");
		assertThat(DadosDaEmpresa.PADRAO.cnpj()).isEqualTo("70.626.908/0001-90");
		assertThat(DadosDaEmpresa.PADRAO.endereco()).isEqualTo("Av. Sete de Setembro, 5388, cj. 903, Batel, Curitiba/PR");
		assertThat(DadosDaEmpresa.PADRAO.email()).isEqualTo("contato@deuretorno.com.br");
		var producao = new Properties();
		// O application.properties dos testes esconde o de produção no classpath: lê o arquivo do repositório
		try (Reader r = Files.newBufferedReader(Path.of("src/main/resources/application.properties"), StandardCharsets.UTF_8)) {
			producao.load(r);
		}
		var lido = DadosDaEmpresa.ligar(producao.getProperty("assistente.empresa.razao-social"), producao.getProperty("assistente.empresa.cnpj"),
				producao.getProperty("assistente.empresa.endereco"), producao.getProperty("assistente.empresa.cidade"),
				producao.getProperty("assistente.empresa.email"));
		assertThat(lido).isEqualTo(DadosDaEmpresa.PADRAO);
		assertThat(producao.getProperty("assistente.empresa.cnpj")).isEqualTo(DadosDaEmpresa.PADRAO.cnpj());
	}

	@Test
	void cn2_campo_ausente_ou_vazio_fica_com_o_padrao_e_o_preenchido_vale() {
		assertThat(DadosDaEmpresa.ligar(null, " ", "", null, null)).isEqualTo(DadosDaEmpresa.PADRAO);
		var outro = DadosDaEmpresa.ligar("Outra Ltda", " 11.222.333/0001-81 ", null, "Ponta Grossa/PR", "oi@outra.exemplo");
		assertThat(outro.cnpj()).isEqualTo("11.222.333/0001-81");
		assertThat(outro.linhaDoEmail()).isEqualTo("Outra Ltda · CNPJ 11.222.333/0001-81 · Ponta Grossa/PR");
		assertThat(outro.endereco()).isEqualTo(DadosDaEmpresa.PADRAO.endereco());
	}

	@Test
	void cn2_formato_errado_derruba_a_subida_sem_citar_o_valor() {
		assertThatThrownBy(() -> DadosDaEmpresa.ligar(null, "70626908000190", null, null, null)).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("cnpj").hasMessageNotContaining("70626908000190");
		assertThatThrownBy(() -> DadosDaEmpresa.ligar(null, null, null, null, "sem-arroba")).hasMessageContaining("email");
		assertThatThrownBy(() -> DadosDaEmpresa.ligar("Linha\nquebrada", null, null, null, null)).hasMessageContaining("uma linha");
		assertThatThrownBy(() -> DadosDaEmpresa.ligar(null, null, "x".repeat(201), null, null)).hasMessageContaining("uma linha");
	}

	@Test
	void cn2_a_tela_recebe_so_os_quatro_campos_publicos() {
		assertThat(DadosDaEmpresa.PADRAO.paraATela()).containsOnlyKeys("razao_social", "cnpj", "endereco", "email");
		assertThat(DadosDaEmpresa.PADRAO.linhaDoEmail()).isEqualTo("Deu Retorno Ltda · CNPJ 70.626.908/0001-90 · Curitiba/PR");
	}

	/** A página de manutenção do Caddy não chama a API: o texto fixo dela tem de ser o mesmo da fonte única. */
	@Test
	void cn2_a_pagina_de_manutencao_traz_a_mesma_identificacao() throws Exception {
		String pagina = Files.readString(Path.of("deploy/vps/caddy/manutencao/manutencao.html"), StandardCharsets.UTF_8);
		var e = DadosDaEmpresa.PADRAO;
		assertThat(pagina).contains(e.razaoSocial() + " · CNPJ " + e.cnpj() + " · " + e.endereco());
	}
}
