package br.com.confirmia.assistente.atendimento.painel;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.EmpresaDoAtendimento;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.cliente.PainelDoCliente;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.numeros.Falha502;
import br.com.confirmia.assistente.numeros.NumerosDoPerfil;
import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;
import br.com.confirmia.assistente.numeros.evolution.ErroEvolution;
import jakarta.servlet.http.HttpServletRequest;

/**
 * A configuração por número e a visão dos números (rotas.py:341-595): config, comandos, modos, resumo, custos e grupos. A ordem
 * das validações é a do FastAPI: o 422 de caminho e corpo (numa lista só), o 404 do número, depois as regras do handler.
 */
@RestController
@NoPerfilAtendimento
class ConfigDoNumeroController {

	private static final String ROTA = "/api/atendimento";
	private static final String ROTA_NUMERO = ROTA + "/numeros/{numero_id}";
	static final String MENSAGEM_FONTE_UNICA = "as instruções e a base da IA são editadas em Configurar a IA (na equipe, pelo \"ver como\" do cliente); esta rota não as grava";

	private final GravacaoDaConfig gravacao;
	private final ResumoDosNumeros resumo;
	private final ConfigDoAtendimento configs;
	private final EmpresaDoAtendimento empresa;
	private final NumerosDoPerfil doPerfil;
	private final ClienteEvolution evolution;
	private final PainelDoCliente painel;

	ConfigDoNumeroController(GravacaoDaConfig gravacao, ResumoDosNumeros resumo, ConfigDoAtendimento configs,
			EmpresaDoAtendimento empresa, NumerosDoPerfil doPerfil, ClienteEvolution evolution, PainelDoCliente painel) {
		this.painel = painel;
		this.gravacao = gravacao;
		this.resumo = resumo;
		this.configs = configs;
		this.empresa = empresa;
		this.doPerfil = doPerfil;
		this.evolution = evolution;
	}

	@ExceptionHandler(ErroEvolution.class)
	ResponseEntity<Falha502> falhaDaEvolution(ErroEvolution erro) {
		return NumerosDoPerfil.resposta502(erro.codigo());
	}

	private static long idDoCaminho(String bruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", bruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		return id;
	}

	@GetMapping(ROTA_NUMERO + "/config")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_config", nivel = "ver")
	Map<String, Object> obter(@PathVariable("numero_id") String idBruto) {
		long id = idDoCaminho(idBruto);
		doPerfil.numeroExistente(id);
		return comEditavelAqui(gravacao.saida(id));
	}

	@PutMapping(ROTA_NUMERO + "/config")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_config", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> gravar(@PathVariable("numero_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", idBruto, 1, Long.MAX_VALUE);
		var corpo = ModelosDoPainel.lerConfigIn(Pydantic.corpoJson(requisicao, erros), erros);
		erros.lancarSeHouver();
		doPerfil.numeroExistente(id);
		// U14: onde o Configurar a IA existe (painel do cliente ligado e cliente fora da instalação), as seções dele são a fonte única das instruções e da base: a equipe as lê aqui e as edita pelo
		// "ver como". Onde ele não existe (a instalação, ou a chave desligada), esta rota segue sendo o único jeito de editar e grava como antes.
		if (painel.modoCliente() && (corpo.campos().containsKey("ia_instrucoes") || corpo.campos().containsKey("ia_base"))) {
			throw new ErroHttp(422, MENSAGEM_FONTE_UNICA);
		}
		return comEditavelAqui(gravacao.gravar(id, corpo.campos()));
	}

	/** U14: {@code ia_editavel_aqui} diz à tela se instruções e base se editam por esta rota (verdadeiro) ou só pelo Configurar a IA (falso): a mesma regra do painel do cliente. */
	private Map<String, Object> comEditavelAqui(Map<String, Object> config) {
		var saida = new LinkedHashMap<>(config);
		saida.put("ia_editavel_aqui", !painel.modoCliente());
		return saida;
	}

	/** Qual número é o de comandos (spec 27), para a marca na tela Números, e se o gateway está ligado. */
	@GetMapping(ROTA + "/comandos")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_config", nivel = "ver")
	Map<String, Object> numeroDeComandos() {
		var saida = new LinkedHashMap<String, Object>();
		saida.put("numero_id", configs.numeroDeComandosId());
		saida.put("gateway_ativo", empresa.gatewayAtivo());
		return saida;
	}

	/** O modo e o papel de todos os números (spec 32). Número sem linha é desligado/atendimento, sem escrever nada. */
	@GetMapping(ROTA + "/modos")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_config", nivel = "ver")
	List<Map<String, Object>> modos() {
		return resumo.modos();
	}

	@GetMapping(ROTA + "/numeros/resumo")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_config", nivel = "ver")
	List<Map<String, Object>> resumoDosNumeros() {
		return resumo.resumo();
	}

	@GetMapping(ROTA_NUMERO + "/custos")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_config", nivel = "ver")
	Map<String, Object> custos(@PathVariable("numero_id") String idBruto) {
		long id = idDoCaminho(idBruto);
		doPerfil.numeroExistente(id);
		return resumo.custos(id);
	}

	/** Os grupos do WhatsApp de que a instância do número participa (para escolher o grupo interno). */
	@GetMapping(ROTA_NUMERO + "/grupos")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_config", nivel = "ver")
	List<Map<String, Object>> grupos(@PathVariable("numero_id") String idBruto) {
		long id = idDoCaminho(idBruto);
		return evolution.listarGrupos(doPerfil.numeroDoPerfil(id, "listar os grupos").instancia());
	}
}
