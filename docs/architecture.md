# Architecture

The eApply gateway receives instances from eApply and hands them to FINT Flyt through
[flyt-gateway-starter](https://github.com/FINTLabs/fint-flyt-gateway-starter), which does the processing; see its
[architecture](https://github.com/FINTLabs/fint-flyt-gateway-starter/blob/main/docs/architecture.md). Blue is the
gateway, turquoise is other systems.

## C4 level 1: System context

```mermaid
C4Context
    title eApply gateway

    System_Ext(source, "eApply", "Sends instances.")
    System_Ext(nam, "NAM", "OAuth2 tokens.")
    System(gateway, "fint-flyt-eapply-gateway", "Maps eApply instances to Flyt.")
    System_Ext(kafka, "Kafka", "Instance and error events, FINT resources.")
    System_Ext(flyt, "FLYT services", "intgr-conf, file-service, history-service.")

    Rel(source, nam, "Fetches token")
    Rel(source, gateway, "HTTP")
    Rel(gateway, nam, "Validates, fetches token")
    Rel(gateway, kafka, "Pub/sub")
    Rel(gateway, flyt, "HTTP")

    UpdateRelStyle(source, nam, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="-35", $offsetY="-30")
    UpdateRelStyle(source, gateway, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="10")
    UpdateRelStyle(gateway, nam, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="20")
    UpdateRelStyle(gateway, kafka, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="-35", $offsetY="-30")
    UpdateRelStyle(gateway, flyt, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="10")
    UpdateElementStyle(gateway, $bgColor="#93C5FD", $fontColor="#1F2937", $borderColor="#3B82F6")
    UpdateElementStyle(source, $bgColor="#A5F3FC", $fontColor="#1F2937", $borderColor="#06B6D4")
    UpdateElementStyle(nam, $bgColor="#A5F3FC", $fontColor="#1F2937", $borderColor="#06B6D4")
    UpdateElementStyle(kafka, $bgColor="#A5F3FC", $fontColor="#1F2937", $borderColor="#06B6D4")
    UpdateElementStyle(flyt, $bgColor="#A5F3FC", $fontColor="#1F2937", $borderColor="#06B6D4")
    UpdateLayoutConfig($c4ShapeInRow="2", $c4BoundaryInRow="1")
```

- **Security:** flyt-security-starter only lets eApply's NAM client reach `/api/eapply/**` (`novari.flyt.security.external`,
  source application `EAPPLY`). The client ID comes from the secret `fint-flyt-eapply-oauth2-client`, which
  authorization-service owns. Internal calls use NAM client credentials.

## C4 level 3: Components

```mermaid
C4Component
    title Components of the eApply gateway

    Component_Ext(source, "eApply", "HTTP client", "Instances and status.")
    Component(controller, "EapplyInstanceController", "Spring MVC", "JSON or multipart instances, status.")
    Component(metadata, "EapplyIntegrationMetadataController", "Spring MVC", "Form definitions, validated and mapped.")
    Component_Ext(processors, "InstanceProcessor", "flyt-gateway-starter", "Created in EapplyInstanceProcessorConfiguration. Validates, checks, publishes.")
    Component_Ext(services, "Kafka and services", "flyt-gateway-starter", "Events, files, history.")
    Component(mappers, "EapplyInstanceMapper", "Kotlin", "eApply model to InstanceObject.")
    Component(resources, "ResourceRepository", "flyt-cache, Spring Kafka", "Personalressurs and arkivressurs, for saksansvarlig.")

    Rel(source, controller, "Posts")
    Rel(controller, processors, "Delegates")
    Rel(processors, mappers, "Maps")
    Rel(source, metadata, "Posts forms")
    Rel(metadata, services, "Publishes")
    Rel(processors, services, "Publishes")
    Rel(mappers, resources, "Looks up")

    UpdateRelStyle(source, controller, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="-35", $offsetY="-30")
    UpdateRelStyle(controller, processors, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="10")
    UpdateRelStyle(processors, mappers, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="20")
    UpdateRelStyle(source, metadata, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="-35", $offsetY="-30")
    UpdateRelStyle(metadata, services, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="10")
    UpdateRelStyle(processors, services, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="20")
    UpdateRelStyle(mappers, resources, $textColor="#3B82F6", $lineColor="#3B82F6", $offsetX="10")
    UpdateElementStyle(controller, $bgColor="#93C5FD", $fontColor="#1F2937", $borderColor="#3B82F6")
    UpdateElementStyle(mappers, $bgColor="#93C5FD", $fontColor="#1F2937", $borderColor="#3B82F6")
    UpdateElementStyle(metadata, $bgColor="#93C5FD", $fontColor="#1F2937", $borderColor="#3B82F6")
    UpdateElementStyle(resources, $bgColor="#93C5FD", $fontColor="#1F2937", $borderColor="#3B82F6")
    UpdateElementStyle(source, $bgColor="#A5F3FC", $fontColor="#1F2937", $borderColor="#06B6D4")
    UpdateElementStyle(processors, $bgColor="#A5F3FC", $fontColor="#1F2937", $borderColor="#06B6D4")
    UpdateElementStyle(services, $bgColor="#A5F3FC", $fontColor="#1F2937", $borderColor="#06B6D4")
    UpdateLayoutConfig($c4ShapeInRow="2", $c4BoundaryInRow="1")
```

- **EapplyInstanceController:** `POST /api/eapply/instances` takes an instance as JSON, or as multipart with an
  `instance` part and file parts; `GET .../{sourceApplicationInstanceId}/status` returns the archive case ID.
- **EapplyInstanceProcessorConfiguration:** creates the `MultipartInstanceProcessor` with `metadata.formId` as integration ID
  and `metadata.instanceId` as instance ID.
- **EapplyInstanceMapper:** maps fields, groups and repeated groups to `InstanceObject`, and stores the files that values
  with `partName` refer to through the `persistFile` callback. `Case.ResponsibleEmail` becomes `saksansvarlig`, the
  arkivressurs of the person with that email; an unknown email rejects the instance.
- **ResourceRepository:** personalressurs and arkivressurs in `FlytCache`, filled by `@KafkaListener`s on the entity
  topics. They seek to the beginning on assignment, cache by record key, and a tombstone removes the entry.
- **EapplyIntegrationMetadataController:** `POST /api/eapply/metadata` validates a form definition with
  `EapplyFormDefinitionValidator`, maps it with `EapplyFormDefinitionMapper` and publishes it through the starter's
  `IntegrationMetadataProcessor`.
- **EapplyCaseStatusService:** looks up the archive case ID in history-service through the starter's `HistoryClient`.
- **Swagger UI:** `/api/eapply/swagger-ui`, public through the exact routes in `novari.flyt.security.public-paths`.
