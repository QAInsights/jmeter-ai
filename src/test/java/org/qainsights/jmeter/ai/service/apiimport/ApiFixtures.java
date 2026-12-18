package org.qainsights.jmeter.ai.service.apiimport;

/** Sample API descriptions and recordings shared by the import tests. */
public final class ApiFixtures {

    private ApiFixtures() {
    }

    public static final String OPENAPI_YAML = """
            openapi: 3.0.1
            info:
              title: Pet Store
              version: "1.0"
            servers:
              - url: https://{env}.example.com/v1
                variables:
                  env:
                    default: api
            security:
              - bearerAuth: []
            paths:
              /pets:
                get:
                  operationId: listPets
                  parameters:
                    - name: limit
                      in: query
                      schema:
                        type: integer
                        example: 20
                    - $ref: '#/components/parameters/Trace'
                  responses:
                    200:
                      description: ok
                post:
                  operationId: createPet
                  summary: Create a pet
                  requestBody:
                    content:
                      application/json:
                        schema:
                          $ref: '#/components/schemas/Pet'
                  responses:
                    201:
                      description: created
              /pets/{petId}:
                parameters:
                  - name: petId
                    in: path
                    required: true
                    schema:
                      type: string
                get:
                  operationId: getPet
                  security: []
                  responses:
                    200:
                      description: ok
                delete:
                  security:
                    - apiKey: []
                  responses:
                    204:
                      description: gone
            components:
              parameters:
                Trace:
                  name: X-Trace
                  in: header
                  schema:
                    type: string
                    default: abc
              securitySchemes:
                bearerAuth:
                  type: http
                  scheme: bearer
                apiKey:
                  type: apiKey
                  in: header
                  name: X-API-Key
              schemas:
                Pet:
                  type: object
                  properties:
                    id:
                      type: integer
                      readOnly: true
                    name:
                      type: string
                      example: Rex
                    tags:
                      type: array
                      items:
                        type: string
                    owner:
                      $ref: '#/components/schemas/Owner'
                Owner:
                  type: object
                  properties:
                    email:
                      type: string
                      format: email
                    pets:
                      type: array
                      items:
                        $ref: '#/components/schemas/Pet'
            """;

    public static final String SWAGGER_JSON = """
            {
              "swagger": "2.0",
              "info": {"title": "Orders", "version": "2"},
              "host": "orders.example.com:8443",
              "basePath": "/api",
              "schemes": ["http", "https"],
              "consumes": ["application/json"],
              "securityDefinitions": {"basic": {"type": "basic"}},
              "paths": {
                "/orders": {
                  "post": {
                    "operationId": "placeOrder",
                    "security": [{"basic": []}],
                    "parameters": [
                      {"in": "body", "name": "body", "schema": {"$ref": "#/definitions/Order"}}
                    ],
                    "responses": {"200": {"description": "ok"}}
                  }
                },
                "/login": {
                  "post": {
                    "consumes": ["application/x-www-form-urlencoded"],
                    "parameters": [
                      {"in": "formData", "name": "user", "type": "string", "default": "demo"},
                      {"in": "formData", "name": "remember", "type": "boolean"}
                    ],
                    "responses": {"200": {"description": "ok"}}
                  }
                }
              },
              "definitions": {
                "Order": {"type": "object", "properties": {
                  "sku": {"type": "string", "enum": ["A1", "B2"]},
                  "quantity": {"type": "integer"}}}
              }
            }
            """;

    public static final String HAR = """
            {"log": {"version": "1.2", "pages": [{"title": "Shop"}], "entries": [
              {"request": {"method": "GET", "url": "https://shop.example.com/",
                 "headers": [{"name": "Host", "value": "shop.example.com"},
                             {"name": "User-Agent", "value": "Mozilla"},
                             {"name": "Cookie", "value": "sid=secret-cookie"}],
                 "queryString": []},
               "response": {"status": 200, "content": {"mimeType": "text/html", "text": "<html>BIG BODY</html>"}}},
              {"request": {"method": "GET", "url": "https://shop.example.com/static/app.js?v=3",
                 "headers": [], "queryString": [{"name": "v", "value": "3"}]},
               "response": {"status": 200, "content": {"mimeType": "application/javascript", "text": "var a;"}}},
              {"request": {"method": "GET", "url": "https://cdn.example.net/logo.png", "headers": [],
                 "queryString": []},
               "response": {"status": 200, "content": {"mimeType": "image/png", "text": "AAAA"}}},
              {"request": {"method": "GET", "url": "https://shop.example.com/api/items?q=red%20shoe&page=2",
                 "headers": [{"name": "User-Agent", "value": "Mozilla"},
                             {"name": "Authorization", "value": "Bearer top-secret"},
                             {"name": "Accept", "value": "application/json"}],
                 "queryString": [{"name": "q", "value": "red shoe"}, {"name": "page", "value": "2"}]},
               "response": {"status": 200, "content": {"mimeType": "application/json; charset=utf-8",
                 "text": "{\\"items\\":[]}"}}},
              {"request": {"method": "POST", "url": "https://shop.example.com/api/cart?src=web",
                 "headers": [{"name": "User-Agent", "value": "Mozilla"},
                             {"name": "Content-Type", "value": "application/json"},
                             {"name": "X-CSRF-Token", "value": "csrf-secret"}],
                 "queryString": [{"name": "src", "value": "web"}],
                 "postData": {"mimeType": "application/json", "text": "{\\"sku\\":\\"A1\\"}"}},
               "response": {"status": 201, "content": {"mimeType": "application/json"}}},
              {"request": {"method": "POST", "url": "https://auth.example.org/login",
                 "headers": [{"name": "User-Agent", "value": "Mozilla"}], "queryString": [],
                 "postData": {"mimeType": "application/x-www-form-urlencoded",
                   "params": [{"name": "user", "value": "demo"}, {"name": "pass", "value": "pw"}],
                   "text": "user=demo&pass=pw"}},
               "response": {"status": 302, "content": {"mimeType": ""}}}
            ]}}
            """;
}
