package br.com.confirmia.assistente.base.termos;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * Spec U (U1, D4): o que vai ao ar. CAU1.1 e CAU1.3: documento vigente sem nota interna, sem link do cofre, sem {@code [A CONFIRMAR} e sem campo
 * {@code [EM MAIÚSCULAS]}; CAU1.2: a versão 1 segue servida com o mesmo sha256. O teste de publicação reprova enquanto o dono não completar os dados (de propósito).
 */
class PublicacaoDosTermosTest {

	/** Campo a preencher: colchetes só com maiúsculas, espaço e hífen. Não pega {@code [texto](link)} nem {@code [A CONFIRMAR: ...]} (esse é do outro padrão). */
	private static final Pattern CAMPO = Pattern.compile("\\[[A-ZÁÉÍÓÚÂÊÔÃÕÇ][A-ZÁÉÍÓÚÂÊÔÃÕÇ \\-]*\\](?!\\()");

	private static final Map<String, String> SHA_DA_VERSAO_1 = Map.of(
			"termos-de-uso", "31fc5aee855e355ef51c77300ca93c243e9af49543fa7ff943e3c9b2bf689e47",
			"privacidade", "88913db3e6c46ffdd08e4adbbf21d95888aef0ac8c947052e3d61d5603a9cfbf",
			"contrato-de-servico", "b2a6abf946714e1fc28fff4311eb5d547865e3a69ba54aef2fb528b5d541a626",
			"tratamento-de-dados", "f59e6bccea8bcaf21b562a8442aed82cc2fed4ae5e4084a502bdb22e8b459bdf",
			"termo-do-teste", "b2cdd1bccf5598bb3144e8842beecf6019dbc6dcdb87a5b700940747e4dc776e",
			"termo-de-risco-da-conexao", "9e402b9db706cae266549fa0f9b486fcad321f3dc8f8eea827e214165ede9a1e");

	/** Spec CN, CN1: as versões que vigoravam antes da v3 (aceitas em produção) seguem servidas com o mesmo sha256 do manifesto anterior. */
	private static final Map<String, String[]> SHA_DA_VERSAO_ANTERIOR = Map.of(
			"termos-de-uso", new String[]{"2", "a3554440a67290875592fd3d8cb7a08595e8e75d85eacd358d65e02b24584b1e"},
			"privacidade", new String[]{"3", "de6906a7845186c24da3a0097fb51f8f65f519b75b00c5192e8c0b66e459392b"},
			"contrato-de-servico", new String[]{"2", "0c7597dbe8b9626b0d81e20ba5a38c32784e016af88b414665cf3dcfb6a78843"},
			"tratamento-de-dados", new String[]{"2", "2041118c40b3ea978aa0de1487b08bcab4e71b3e3571cffd77f03124006433c5"},
			"termo-do-teste", new String[]{"2", "a8d03c1cc4718f15cc6bd38401c1dcca111635ba90400231a3591b0bbdd821d7"},
			"termo-de-risco-da-conexao", new String[]{"2", "ed73a35f5344749a8b5a0b59755490c8d11a9bf89e7baf5c809e7b26689cbcca"});

	private static DocumentosVigentes real() {
		return new DocumentosVigentes(new ClassPathResource("termos/manifesto.json"));
	}

	private static List<String> problemas(String texto, boolean comPendentes) {
		var achados = new ArrayList<String>();
		for (String proibido : List.of("Nota interna", "[[", "Volta para")) {
			if (texto.contains(proibido)) {
				achados.add(proibido);
			}
		}
		if (comPendentes) {
			if (texto.contains("[A CONFIRMAR")) {
				achados.add("[A CONFIRMAR");
			}
			var m = CAMPO.matcher(texto);
			while (m.find()) {
				achados.add(m.group());
			}
		}
		return achados;
	}

	@Test
	void o_detector_pega_o_pendente_e_ignora_link_de_markdown() {
		assertThat(problemas("a [CNPJ] b [NÚMERO] c [E-MAIL DO ENCARREGADO] d [A CONFIRMAR: x] e [[Jurídico]] f *Nota interna*", true))
				.contains("[CNPJ]", "[NÚMERO]", "[E-MAIL DO ENCARREGADO]", "[A CONFIRMAR", "[[", "Nota interna");
		assertThat(problemas("veja os [Termos de uso](/termos/termos-de-uso) e [ABC](/x)", true)).isEmpty();
	}

	@Test
	void cau1_1_documento_vigente_sem_nota_interna_sem_link_do_cofre_e_sem_cabecalho_do_cofre() {
		assertThat(real().vigentes()).hasSize(6);
		for (var d : real().vigentes()) {
			assertThat(d.versao()).as(d.codigo()).isEqualTo("privacidade".equals(d.codigo()) ? "4" : "3");
			assertThat(problemas(real().texto(d.codigo(), d.versao()).orElseThrow(), false)).as(d.codigo()).isEmpty();
		}
	}

	@Test
	void cau1_3_documento_vigente_sem_pendente_para_publicar() {
		var reprovados = new ArrayList<String>();
		for (var d : real().vigentes()) {
			var achados = problemas(real().texto(d.codigo(), d.versao()).orElseThrow(), true);
			if (!achados.isEmpty()) {
				reprovados.add(d.codigo() + " " + achados);
			}
		}
		assertThat(reprovados).as("pendências do dono antes de publicar").isEmpty();
	}

	/** Spec CN, CN1: com o CNPJ emitido, nenhum vigente fica com dado da empresa pendente nem com a sede antiga de Ponta Grossa. */
	@Test
	void cn1_vigentes_com_cnpj_e_sede_de_curitiba_sem_pendente_nem_endereco_antigo() {
		var reprovados = new ArrayList<String>();
		for (var d : real().vigentes()) {
			var texto = real().texto(d.codigo(), d.versao()).orElseThrow();
			for (String proibido : List.of("(a informar)", "a informar", "Travessa Debret", "Ponta Grossa/PR, sede", "RASCUNHO")) {
				if (texto.contains(proibido)) {
					reprovados.add(d.codigo() + " " + proibido);
				}
			}
			if (!texto.contains("CNPJ 70.626.908/0001-90") || !texto.contains("Av. Sete de Setembro, 5388, conj. 903")) {
				reprovados.add(d.codigo() + " sem CNPJ ou sede");
			}
		}
		assertThat(reprovados).isEmpty();
	}

	@Test
	void cn1_versoes_anteriores_continuam_servidas_com_o_mesmo_sha256() {
		var termos = real();
		SHA_DA_VERSAO_ANTERIOR.forEach((codigo, versaoESha) -> {
			assertThat(termos.vigente(codigo).orElseThrow().versao()).as(codigo).isNotEqualTo(versaoESha[0]);
			assertThat(termos.sha256(codigo, versaoESha[0])).as(codigo + " " + versaoESha[0]).contains(versaoESha[1]);
		});
	}

	@Test
	void cau1_2_a_versao_1_continua_servida_com_o_mesmo_sha256() {
		var termos = real();
		SHA_DA_VERSAO_1.forEach((codigo, sha) -> {
			assertThat(termos.existe(codigo, "1")).as(codigo).isTrue();
			assertThat(termos.sha256(codigo, "1")).as(codigo).contains(sha);
		});
	}
}
