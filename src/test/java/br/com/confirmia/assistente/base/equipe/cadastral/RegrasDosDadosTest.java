package br.com.confirmia.assistente.base.equipe.cadastral;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import br.com.confirmia.assistente.base.erro.ErroDeValidacao;
import br.com.confirmia.assistente.base.erro.Erros;
import tools.jackson.databind.json.JsonMapper;

/** Spec D, D1 (CAD1.5 e CAD1.6): a leitura, a validação e o "completo" da ficha cadastral. Valores sintéticos. */
class RegrasDosDadosTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String CPF_VALIDO = "52998224725";
	private static final String CNPJ_VALIDO = "11222333000181";

	/** Valida só os campos do mapa (como um pedido parcial sobre uma ficha vazia) e devolve os campos com erro. */
	private static List<String> camposComErro(Map<String, @Nullable String> pedido) {
		var erros = new Erros();
		var ficha = new HashMap<String, @Nullable String>(pedido);
		RegrasDosDados.validar(ficha, Set.copyOf(pedido.keySet()), erros, List.of("body"));
		if (erros.vazio()) {
			return List.of();
		}
		ErroDeValidacao e = erros.excecao();
		return e.erros().stream().map(x -> (String) x.loc().get(x.loc().size() - 1)).toList();
	}

	private static Map<String, @Nullable String> lido(String json) {
		var erros = new Erros();
		var mapa = RegrasDosDados.lerCorpo(JSON.readTree(json), erros, List.of("body"));
		assertThat(erros.vazio()).as("sem erro de leitura").isTrue();
		return mapa;
	}

	@Test
	void cpf_e_cnpj_com_digito_certo_passam_e_com_digito_errado_ou_repetido_falham() {
		assertThat(camposComErro(Map.of("documento", CPF_VALIDO))).isEmpty();
		assertThat(camposComErro(Map.of("documento", CNPJ_VALIDO))).isEmpty();
		assertThat(camposComErro(Map.of("documento", "52998224726"))).containsExactly("documento");
		assertThat(camposComErro(Map.of("documento", "11222333000182"))).containsExactly("documento");
		assertThat(camposComErro(Map.of("documento", "11111111111"))).as("só dígitos repetidos").containsExactly("documento");
		assertThat(camposComErro(Map.of("documento", "00000000000000"))).containsExactly("documento");
		assertThat(camposComErro(Map.of("documento", "123"))).as("tamanho").containsExactly("documento");
		assertThat(camposComErro(Map.of("responsavel_cpf", "52998224726"))).containsExactly("responsavel_cpf");
		assertThat(camposComErro(Map.of("responsavel_cpf", CPF_VALIDO))).isEmpty();
	}

	@Test
	void documento_incoerente_com_o_tipo_de_pessoa_e_recusado() {
		var pf = new LinkedHashMap<String, @Nullable String>();
		pf.put("tipo_pessoa", "fisica");
		pf.put("documento", CNPJ_VALIDO);
		assertThat(camposComErro(pf)).containsExactly("documento");
		var pj = new LinkedHashMap<String, @Nullable String>();
		pj.put("tipo_pessoa", "juridica");
		pj.put("documento", CPF_VALIDO);
		assertThat(camposComErro(pj)).containsExactly("documento");
		pj.put("documento", CNPJ_VALIDO);
		assertThat(camposComErro(pj)).isEmpty();
		pf.put("documento", CPF_VALIDO);
		assertThat(camposComErro(pf)).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({"responsavel_telefone,1198765432,true", "responsavel_telefone,11987654321,true", "responsavel_telefone,119876543,false",
			"responsavel_telefone,119876543210,false",
			"cep,01001000,true", "cep,0100100,false", "cep,010010000,false", "uf,SP,true", "uf,XX,false", "tipo_pessoa,fisica,true", "tipo_pessoa,pessoa,false",
			"responsavel_papel,socio,true", "responsavel_papel,chefe,false", "email_fiscal,nota@exemplo.com.br,true", "email_fiscal,sem-arroba,false",
			"responsavel_email,a@b,false", "codigo_ibge,3550308,true", "codigo_ibge,35503,false"})
	void formato_de_cada_campo(String campo, String valor, boolean valido) {
		assertThat(camposComErro(Map.of(campo, valor)).isEmpty()).isEqualTo(valido);
	}

	@Test
	void limites_de_tamanho() {
		assertThat(camposComErro(Map.of("nome_do_negocio", "n".repeat(120)))).isEmpty();
		assertThat(camposComErro(Map.of("nome_do_negocio", "n".repeat(121)))).containsExactly("nome_do_negocio");
		assertThat(camposComErro(Map.of("numero", "1".repeat(21)))).containsExactly("numero");
		assertThat(camposComErro(Map.of("email_fiscal", "a".repeat(250) + "@b.co"))).containsExactly("email_fiscal");
	}

	@Test
	void a_leitura_normaliza_apara_e_limpa_o_vazio_sem_tocar_no_que_nao_veio() {
		var m = lido(
				"{\"documento\":\" 529.982.247-25 \",\"responsavel_telefone\":\"(11) 98765-4321\",\"cep\":\"01001-000\",\"uf\":\"sp\",\"email_fiscal\":\" Nota@Exemplo.COM \","
						+ "\"complemento\":\"   \",\"cidade\":null,\"tipo_pessoa\":\"Fisica\"}");
		assertThat(m).containsEntry("documento", CPF_VALIDO).containsEntry("responsavel_telefone", "11987654321").containsEntry("cep", "01001000")
				.containsEntry("uf", "SP").containsEntry("email_fiscal", "nota@exemplo.com").containsEntry("tipo_pessoa", "fisica");
		assertThat(m).containsEntry("complemento", null).containsEntry("cidade", null);
		assertThat(m).doesNotContainKey("bairro");
	}

	@Test
	void campo_desconhecido_e_tipo_errado_sao_422() {
		var erros = new Erros();
		RegrasDosDados.lerCorpo(JSON.readTree("{\"cpf_do_gato\":\"1\",\"numero\":12}"), erros, List.of("body"));
		assertThat(erros.tamanho()).isEqualTo(2);
	}

	@Test
	void cad1_6_salvar_parcial_so_valida_o_que_veio_e_o_completo_lista_o_que_falta() {
		var parcial = new LinkedHashMap<String, @Nullable String>();
		parcial.put("responsavel_telefone", "11987654321");
		assertThat(camposComErro(parcial)).isEmpty();
		var faltando = RegrasDosDados.faltando(parcial);
		assertThat(faltando).containsExactlyElementsOf(RegrasDosDados.OBRIGATORIOS.stream().filter(c -> !c.equals("responsavel_telefone")).toList());
		assertThat(faltando).doesNotContain("complemento", "responsavel_cpf", "codigo_ibge");
	}

	@Test
	void ficha_com_os_quinze_obrigatorios_e_completa_e_vazio_ou_branco_conta_como_falta() {
		var ficha = new LinkedHashMap<String, @Nullable String>();
		for (String campo : RegrasDosDados.OBRIGATORIOS) {
			ficha.put(campo, "x");
		}
		// um CPF com dígito verificador válido (spec X, lote 2: documento inválido conta como falta)
		ficha.put("documento", "52998224725");
		assertThat(RegrasDosDados.OBRIGATORIOS).hasSize(15);
		assertThat(RegrasDosDados.faltando(ficha)).isEmpty();
		ficha.put("cep", "  ");
		ficha.put("uf", null);
		assertThat(RegrasDosDados.faltando(ficha)).containsExactly("cep", "uf");
	}

	/** Spec X, lote 2 (DXL2.7, CAXL2.7): o documento com dígito verificador inválido (dado antigo, como o 999.999.999-99 de teste) conta como faltando. */
	@Test
	void documento_com_digito_invalido_conta_como_faltando_e_o_valido_nao() {
		var ficha = new LinkedHashMap<String, @Nullable String>();
		for (String campo : RegrasDosDados.OBRIGATORIOS) {
			ficha.put(campo, "x");
		}
		ficha.put("documento", "99999999999");
		assertThat(RegrasDosDados.faltando(ficha)).containsExactly("documento");
		ficha.put("documento", "52998224725");
		assertThat(RegrasDosDados.faltando(ficha)).isEmpty();
		ficha.put("documento", "11222333000181");
		assertThat(RegrasDosDados.faltando(ficha)).isEmpty();
		ficha.put("documento", "11222333000182");
		assertThat(RegrasDosDados.faltando(ficha)).containsExactly("documento");
	}
}
